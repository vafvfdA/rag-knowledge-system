package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.client.resilience.*;
import com.yizhaoqi.smartpai.config.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeepSeekAppsSafetyTest {
    @Test void holdsPartialOutputUntilModerationAndPreservesFileBlocks() throws Exception { runStream("content_filter", ""); }
    @Test void releasesApprovedOutputAfterFinalEvent() throws Exception { runStream("stop", "待审核文本"); }
    @Test void rejectsStreamWithoutFinalModerationStatus() throws Exception { runStream("unknown", ""); }
    @Test void convertsInputRiskResponseToRefusal() throws Exception { runStream("input_risk", ""); }

    private void runStream(String finishReason, String expected) throws Exception {
        var requestBody = new AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if ("input_risk".equals(finishReason)) {
                byte[] response = "{\"error\":{\"message\":\"Content Exists Risk\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(400, response.length);
                try (var out = exchange.getResponseBody()) { out.write(response); }
                return;
            }
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"待审核文本\"}}]}\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.write(("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"" + finishReason + "\"}]}\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();
        var config = new ModelCallProperties();
        var factory = new ModelWebClientFactory(config);
        try {
            var providers = mock(ModelProviderConfigService.class);
            var router = new LlmProviderRouter(new AiProperties(), mock(RateLimitService.class), mock(UsageQuotaService.class), providers,
                    new ObjectMapper(), factory, new ModelCallGuard(config, mock(ModelCallRateLimiter.class)), config);
            var apps = new DeepSeekAppsProperties();
            apps.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            apps.setApiKey("test-key");
            ReflectionTestUtils.setField(router, "appsClient", new DeepSeekAppsClient(apps, providers));
            ReflectionTestUtils.setField(router, "appsProperties", apps);
            var done = new CountDownLatch(1);
            var error = new AtomicReference<Throwable>();
            var output = new StringBuilder();
            router.streamAppReActTurn("1", List.of(Map.of("role", "user", "content", List.of(
                            Map.of("type", "text", "text", "总结附件"), Map.of("type", "file", "file_id", "file-api-test")))),
                    List.of(), 100, output::append, e -> { error.set(e); done.countDown(); }, t -> done.countDown(), true);
            assertTrue(done.await(10, TimeUnit.SECONDS));
            if ("unknown".equals(finishReason)) assertNotNull(error.get());
            else assertNull(error.get());
            assertEquals(expected, output.toString());
            var sent = new ObjectMapper().readTree(requestBody.get());
            assertEquals("high", sent.path("safety_check").path("level").asText());
            assertEquals("file-api-test", sent.path("messages").get(0).path("content").get(1).path("file_id").asText());
            assertEquals("deepseek-flash", sent.path("model").asText());
            verifyNoInteractions(providers);
        } finally { server.stop(0); factory.shutdown(); }
    }
}
