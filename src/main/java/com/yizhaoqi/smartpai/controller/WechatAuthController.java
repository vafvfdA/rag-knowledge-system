package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.exception.RateLimitExceededException;
import com.yizhaoqi.smartpai.service.RateLimitService;
import com.yizhaoqi.smartpai.service.WechatQrAuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/wechat")
@RequiredArgsConstructor
public class WechatAuthController {
    private final WechatQrAuthService service;
    private final RateLimitService rateLimits;

    @GetMapping("/config")
    public Map<String, Object> config() { return ok(Map.of("enabled", service.available())); }

    @PostMapping("/challenges")
    public Map<String, Object> create(HttpServletRequest request) {
        rateLimits.checkRegisterByIp("wechat:" + request.getRemoteAddr());
        return ok(service.create());
    }

    // 轮询凭证只放请求体，避免 URL、代理访问日志和 Referer 泄露。
    @PostMapping("/poll")
    public Map<String, Object> poll(@RequestBody Challenge request) {
        return ok(service.poll(request.challengeId(), request.pollToken()));
    }

    @PostMapping("/exchange")
    public Map<String, Object> exchange(@RequestBody Challenge request) {
        return ok(service.exchange(request.challengeId(), request.pollToken()));
    }

    @PostMapping("/events")
    public Map<String, Object> event(@RequestHeader("X-Pai-Timestamp") String timestamp,
            @RequestHeader("X-Pai-Nonce") String nonce, @RequestHeader("X-Pai-Signature") String signature,
            @RequestBody byte[] body) {
        service.event(timestamp, nonce, signature, body);
        return ok(Map.of());
    }

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<?> error(CustomException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<?> limited(RateLimitExceededException e) {
        return ResponseEntity.status(429).body(Map.of("code", 429, "message", e.getMessage()));
    }

    private Map<String, Object> ok(Object data) { return Map.of("code", 200, "data", data); }
    public record Challenge(String challengeId, String pollToken) {}
}
