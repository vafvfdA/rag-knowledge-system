package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.config.*;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import com.yizhaoqi.smartpai.wechat.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.RedisScript;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WechatQrAuthServiceTest {
    WechatQrAuthProperties properties = new WechatQrAuthProperties();
    UsageQuotaProperties quota = new UsageQuotaProperties();
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    HashOperations<String,Object,Object> hashes = mock(HashOperations.class);
    ValueOperations<String,String> values = mock(ValueOperations.class);
    UserService users = mock(UserService.class);
    JwtUtils jwt = mock(JwtUtils.class);
    WechatBridgeSigner signer = new WechatBridgeSigner();
    WechatQrAuthService service;
    String id = "a".repeat(32), pollToken = "b".repeat(43);

    @BeforeEach void setup() {
        properties.setEnabled(true);
        properties.setGatewayBaseUrl("http://127.0.0.1:18993");
        properties.setBridgeSecret("test-only-signing-key-".repeat(2));
        properties.setAccountAppId("test-app");
        quota.setUseUserTokenBalance(true);
        when(redis.opsForHash()).thenReturn(hashes);
        when(redis.opsForValue()).thenReturn(values);
        service = new WechatQrAuthService(properties,quota,mock(PaicodingWechatQrGatewayClient.class),signer,
                redis,new ObjectMapper(),users,mock(UserRepository.class),jwt);
    }

    @Test void rejectsUnsignedWrongAccountAndStaleEventsBeforeWritingRedis() throws Exception {
        String timestamp = "" + Instant.now().getEpochSecond(), nonce = "n".repeat(24);
        byte[] body = new ObjectMapper().writeValueAsBytes(Map.of("appId","wrong-app","openId","o_test","eventType","scan","scene","ps_"+id));
        assertThrows(CustomException.class, () -> service.event(timestamp,nonce,"0".repeat(64),body));
        assertThrows(CustomException.class, () -> service.event(timestamp,nonce,signer.sign(properties.getBridgeSecret(),timestamp,nonce,body),body));
        String stale = ""+(Instant.now().getEpochSecond()-1000);
        assertThrows(CustomException.class, () -> service.event(stale,nonce,signer.sign(properties.getBridgeSecret(),stale,nonce,body),body));
        verifyNoInteractions(users);
        verify(redis,never()).execute(any(RedisScript.class),anyList(),any(Object[].class));
    }

    @Test void rejectsWrongPollCredentialAndDisabledBalanceMode() {
        when(hashes.get(anyString(),eq("poll_hash"))).thenReturn(signer.sha256(pollToken));
        assertThrows(CustomException.class, () -> service.exchange(id,"x".repeat(43)));
        quota.setUseUserTokenBalance(false);
        assertFalse(service.available());
        assertThrows(CustomException.class, service::create);
        verifyNoInteractions(users);
    }

    @Test void verifiedIdentityLogsInWithoutInviteAndExchangeIsSingleUse() {
        when(hashes.get(anyString(),eq("poll_hash"))).thenReturn(signer.sha256(pollToken));
        when(redis.execute(any(RedisScript.class),anyList(),eq(signer.sha256(pollToken))))
                .thenReturn("OK:o_test", "UNAVAILABLE");
        User user = new User(); user.setUsername("wx_test");
        when(users.loginOrRegisterWechat("test-app","o_test")).thenReturn(user);
        when(jwt.generateToken("wx_test")).thenReturn("access");
        when(jwt.generateRefreshToken("wx_test")).thenReturn("refresh");
        assertEquals("access",service.exchange(id,pollToken).get("token"));
        assertThrows(CustomException.class, () -> service.exchange(id,pollToken));
        verify(users,times(1)).loginOrRegisterWechat("test-app","o_test");
    }

    @Test void failedAccountCreationReleasesChallengeForRetry() {
        when(hashes.get(anyString(),eq("poll_hash"))).thenReturn(signer.sha256(pollToken));
        when(redis.execute(any(RedisScript.class),anyList(),eq(signer.sha256(pollToken)))).thenReturn("OK:o_test");
        when(users.loginOrRegisterWechat(anyString(),anyString())).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> service.exchange(id,pollToken));
        verify(redis).execute(any(RedisScript.class),anyList(),eq("CONFIRMED"));
    }
}
