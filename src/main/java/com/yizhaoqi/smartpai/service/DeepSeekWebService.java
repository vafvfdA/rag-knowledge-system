package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class DeepSeekWebService {
    @org.springframework.beans.factory.annotation.Autowired
    private AppToolBillingService toolBilling;
    private final DeepSeekAppsClient client;
    private final DeepSeekAppsProperties properties;
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],172800) end; return n", Long.class);

    public DeepSeekWebService(DeepSeekAppsClient client, DeepSeekAppsProperties properties, StringRedisTemplate redis) {
        this.client = client; this.properties = properties; this.redis = redis;
    }

    public void reserve(String userId, boolean upload) {
        if (!properties.isEnabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "扩展能力未启用");
        String key = "deepseek:apps:attempts:" + LocalDate.now(ZoneOffset.UTC) + ":" + userId + ":" + (upload ? "upload" : "web");
        Long used = redis.execute(INCREMENT, List.of(key));
        if (used == null || used > (upload ? properties.getDailyUploads() : properties.getDailyToolRequests()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "今日扩展能力调用额度已用尽");
    }

    public List<WebSource> read(String userId, String url) {
        DeepSeekAppsClient.validatePublicUrl(url);
        reserve(userId, false);
        JsonNode page = toolBilling.web(userId,"FETCH",()->client.fetch(url));
        String content = page.path("content").asText("");
        if (content.isBlank()) throw new IllegalStateException("未取得网页正文，不能将此页作为已读证据");
        return List.of(source(url, page.path("title").asText(url), content, "", false));
    }

    public List<WebSource> search(String userId, String query) {
        if(query==null||query.isBlank()||query.codePointCount(0,query.length())>128)
            throw new IllegalArgumentException("搜索词须为 1 至 128 个字符");
        reserve(userId, false);
        List<WebSource> sources = new ArrayList<>();
        for (JsonNode result : toolBilling.web(userId,"SEARCH",()->client.search(query)).path("results")) {
            String url = result.path("url").asText("");
            try { DeepSeekAppsClient.validatePublicUrl(url); } catch (IllegalArgumentException ignored) { continue; }
            String content = result.path("content").asText("");
            boolean summaryOnly = content.isBlank();
            if (summaryOnly) content = result.path("summary").asText(result.path("snippet").asText(""));
            if (content.isBlank()) continue;
            sources.add(source(url, result.path("title").asText(url), content, result.path("date").asText(""), summaryOnly));
            if (sources.size() >= 5) break;
        }
        return sources;
    }

    private WebSource source(String url, String title, String text, String publishedAt, boolean summaryOnly) {
        int max = summaryOnly ? Math.min(1200, properties.getMaxPageChars()) : properties.getMaxPageChars();
        boolean truncated = text.length() > max;
        return new WebSource(url, title == null || title.isBlank() ? url : title, text.substring(0, Math.min(text.length(), max)), publishedAt,
                Instant.now().toString(), summaryOnly, truncated);
    }

    public record WebSource(String url, String title, String content, String publishedAt, String fetchedAt,
                            boolean summaryOnly, boolean truncated) { }
}
