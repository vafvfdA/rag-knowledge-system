package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

@Service
public class DeepSeekOcrService {
    private final DeepSeekAppsClient client;
    private final String callbackToken = UUID.randomUUID().toString();
    private record Callback(com.yizhaoqi.smartpai.service.parse.DocumentWorkContext.Work work, long expires,
            java.util.concurrent.atomic.AtomicReference<String> error) { }
    private final java.util.Map<String,Callback> callbacks = new java.util.concurrent.ConcurrentHashMap<>();
    public DeepSeekOcrService(DeepSeekAppsClient client) { this.client = client; }
    public String callbackToken() {
        var work=com.yizhaoqi.smartpai.service.parse.DocumentWorkContext.current();
        callbacks.entrySet().removeIf(e->e.getValue().expires()<System.currentTimeMillis());
        String token=UUID.randomUUID().toString();
        callbacks.put(token,new Callback(work,System.currentTimeMillis()+600_000,new java.util.concurrent.atomic.AtomicReference<>()));return token;
    }
    public void verifyCallbackToken(String token) {
        var scoped=token==null?null:callbacks.get(token);
        if(scoped!=null && scoped.expires()>System.currentTimeMillis()) return;
        if (token == null || !MessageDigest.isEqual(callbackToken.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无效 OCR 回调凭据");
    }
    public com.yizhaoqi.smartpai.service.parse.DocumentWorkContext.Work callbackContext(String token) {
        verifyCallbackToken(token); var scoped=callbacks.get(token);return scoped==null?null:scoped.work();
    }
    public void callbackFailed(String token,Exception error) {
        var callback=callbacks.get(token);
        if(callback!=null)callback.error().compareAndSet(null,error.getClass().getSimpleName());
    }
    public void assertCallbackSucceeded(String token) throws java.io.IOException {
        var callback=callbacks.get(token);
        if(callback!=null&&callback.error().get()!=null)throw new java.io.IOException("至少一个页面 OCR 回调失败，停止入库；重试会复用已完成页面（"+callback.error().get()+"）");
    }
    public void releaseCallback(String token) {if(token!=null)callbacks.remove(token);}
    public JsonNode recognize(byte[] image) {
        JsonNode result = client.ocr(image, "page.png");
        if (!result.path("pages").isArray() || result.path("pages").isEmpty())
            throw new IllegalStateException("OCR 没有返回页面");
        for (JsonNode page : result.path("pages")) {
            if (!"stop".equals(page.path("finish_reason").asText()))
                throw new IllegalStateException("OCR 页面不完整，停止入库以免丢失内容");
        }
        return result;
    }
}
