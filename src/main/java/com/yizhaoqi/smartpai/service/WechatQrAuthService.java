package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.config.UsageQuotaProperties;
import com.yizhaoqi.smartpai.config.WechatQrAuthProperties;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import com.yizhaoqi.smartpai.wechat.PaicodingWechatQrGatewayClient;
import com.yizhaoqi.smartpai.wechat.WechatBridgeSigner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WechatQrAuthService {
    private static final String PREFIX = "paismart:wechat:challenge:";
    private static final DefaultRedisScript<Long> CONFIRM = new DefaultRedisScript<>("""
        if redis.call('HGET',KEYS[1],'status') ~= 'PENDING' then return 0 end
        redis.call('HSET',KEYS[1],'status','CONFIRMED','openid',ARGV[1])
        return 1
        """, Long.class);
    private static final DefaultRedisScript<String> CLAIM = new DefaultRedisScript<>("""
        if redis.call('HGET',KEYS[1],'poll_hash') ~= ARGV[1] then return 'INVALID' end
        if redis.call('HGET',KEYS[1],'status') ~= 'CONFIRMED' then return 'UNAVAILABLE' end
        redis.call('HSET',KEYS[1],'status','EXCHANGING')
        return 'OK:' .. redis.call('HGET',KEYS[1],'openid')
        """, String.class);
    private static final DefaultRedisScript<Long> TRANSITION = new DefaultRedisScript<>("""
        if redis.call('HGET',KEYS[1],'status') ~= 'EXCHANGING' then return 0 end
        redis.call('HSET',KEYS[1],'status',ARGV[1])
        return 1
        """, Long.class);

    private final WechatQrAuthProperties properties;
    private final UsageQuotaProperties quotaProperties;
    private final PaicodingWechatQrGatewayClient gateway;
    private final WechatBridgeSigner signer;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final UserService users;
    private final UserRepository userRepository;
    private final JwtUtils jwt;
    private final SecureRandom random = new SecureRandom();

    public WechatQrAuthService(WechatQrAuthProperties properties, UsageQuotaProperties quotaProperties,
            PaicodingWechatQrGatewayClient gateway, WechatBridgeSigner signer, StringRedisTemplate redis,
            ObjectMapper mapper, UserService users, UserRepository userRepository, JwtUtils jwt) {
        this.properties = properties;
        this.quotaProperties = quotaProperties;
        this.gateway = gateway;
        this.signer = signer;
        this.redis = redis;
        this.mapper = mapper;
        this.users = users;
        this.userRepository = userRepository;
        this.jwt = jwt;
    }

    public boolean available() {
        try { requireReady(); return true; }
        catch (CustomException e) { return false; }
    }

    private void requireReady() {
        try {
            properties.requireReady();
            if (!quotaProperties.isUseUserTokenBalance()) throw new IllegalStateException();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new CustomException("扫码登录暂不可用，请使用账号密码登录或稍后重试", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public Map<String, Object> create() {
        requireReady();
        String id = UUID.randomUUID().toString().replace("-", "");
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String pollToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String key = key(id);
        redis.opsForHash().putAll(key, Map.of("status", "PENDING", "poll_hash", signer.sha256(pollToken)));
        redis.expire(key, Duration.ofSeconds(properties.getChallengeTtlSeconds()));
        try {
            String image = gateway.createTemporaryQr(properties.getScenePrefix() + id, properties.getChallengeTtlSeconds());
            Long ttl = redis.getExpire(key);
            if (ttl == null || ttl <= 0) throw new IllegalStateException("Challenge expired");
            return Map.of("challengeId", id, "pollToken", pollToken, "qrImageDataUrl", image, "expiresIn", ttl);
        } catch (RuntimeException e) {
            redis.delete(key);
            throw new CustomException("二维码获取失败，请稍后刷新重试", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public Map<String, Object> poll(String id, String pollToken) {
        requireReady();
        String key = key(id);
        verifyPoll(key, pollToken);
        Object status = redis.opsForHash().get(key, "status");
        Long ttl = redis.getExpire(key);
        return Map.of("status", status == null ? "EXPIRED" : status.toString(), "expiresIn", ttl == null ? 0 : Math.max(0, ttl));
    }

    public Map<String, String> exchange(String id, String pollToken) {
        requireReady();
        String key = key(id);
        verifyPoll(key, pollToken);
        String result = redis.execute(CLAIM, List.of(key), signer.sha256(pollToken));
        if (result == null || !result.startsWith("OK:")) {
            throw new CustomException("二维码尚未确认或已使用，请刷新后重新扫码", HttpStatus.CONFLICT);
        }
        try {
            String openId = result.substring(3);
            User user;
            try {
                user = users.loginOrRegisterWechat(properties.getAccountAppId(), openId);
            } catch (DataIntegrityViolationException duplicateIdentity) {
                // 同一微信同时扫两个二维码时，以数据库唯一身份约束收敛到一个账号。
                user = userRepository.findByWechatAppIdAndWechatOpenId(properties.getAccountAppId(), openId)
                        .orElseThrow(() -> duplicateIdentity);
            }
            Map<String, String> tokens = Map.of("token", jwt.generateToken(user.getUsername()),
                    "refreshToken", jwt.generateRefreshToken(user.getUsername()));
            redis.execute(TRANSITION, List.of(key), "CONSUMED");
            return tokens;
        } catch (RuntimeException e) {
            redis.execute(TRANSITION, List.of(key), "CONFIRMED");
            throw e;
        }
    }

    public void event(String timestamp, String nonce, String signature, byte[] body) {
        requireReady();
        if (body == null || body.length == 0 || body.length > 8192 || timestamp == null
                || !timestamp.matches("[0-9]{10,11}") || nonce == null || !nonce.matches("[A-Za-z0-9_-]{16,64}")) unauthorized();
        long now = Instant.now().getEpochSecond();
        long epoch = Long.parseLong(timestamp);
        if (epoch < now - properties.getBridgeClockSkewSeconds() || epoch > now + properties.getBridgeClockSkewSeconds()
                || !signer.matches(signer.sign(properties.getBridgeSecret(), timestamp, nonce, body), signature)) unauthorized();
        JsonNode event;
        try { event = mapper.readTree(body); }
        catch (Exception e) { throw new CustomException("无效扫码事件", HttpStatus.BAD_REQUEST); }
        String appId = event.path("appId").asText();
        String openId = event.path("openId").asText();
        String type = event.path("eventType").asText();
        String scene = event.path("scene").asText();
        if (!properties.getAccountAppId().equals(appId) || !openId.matches("[A-Za-z0-9_-]{1,128}")
                || !("scan".equals(type) || "subscribe".equals(type))
                || !scene.startsWith(properties.getScenePrefix())) unauthorized();
        String key = key(scene.substring(properties.getScenePrefix().length()));
        String replayKey = "paismart:wechat:replay:" + signer.sha256(timestamp + "\n" + nonce);
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(replayKey, "1", Duration.ofSeconds(properties.getBridgeReplayTtlSeconds())))) {
            throw new CustomException("重复的扫码事件", HttpStatus.CONFLICT);
        }
        redis.execute(CONFIRM, List.of(key), openId);
    }

    private String key(String id) {
        if (id == null || !id.matches("[a-f0-9]{32}")) throw new CustomException("无效二维码", HttpStatus.BAD_REQUEST);
        return PREFIX + id;
    }

    private void verifyPoll(String key, String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) unauthorized();
        Object hash = redis.opsForHash().get(key, "poll_hash");
        if (hash == null) throw new CustomException("二维码已过期，请刷新", HttpStatus.GONE);
        if (!signer.matches(hash.toString(), signer.sha256(token))) unauthorized();
    }

    private void unauthorized() { throw new CustomException("无效扫码凭证", HttpStatus.UNAUTHORIZED); }
}
