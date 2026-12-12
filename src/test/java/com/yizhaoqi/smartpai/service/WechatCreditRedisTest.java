package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.config.UsageQuotaProperties;
import com.yizhaoqi.smartpai.model.*;
import com.yizhaoqi.smartpai.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.net.ServerSocket;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WechatCreditRedisTest {
    @Test void invitationRechargeAndDocumentDebitShareOneEffectiveBalanceWithoutDuplicateCredit() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        Process process;
        try {
            process = new ProcessBuilder("redis-server", "--bind", "127.0.0.1", "--port", String.valueOf(port),
                    "--save", "", "--appendonly", "no").redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (java.io.IOException missingRedis) {
            Assumptions.assumeTrue(false, "redis-server is required for this local integration test"); return;
        }
        LettuceConnectionFactory factory = new LettuceConnectionFactory("127.0.0.1", port);
        try {
            factory.afterPropertiesSet();factory.start();
            StringRedisTemplate redis = new StringRedisTemplate(factory);
            long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while (true) {
                try (var connection = factory.getConnection()) { connection.ping();break; }
                catch (Exception e) { if(System.nanoTime()>deadline)throw e;Thread.sleep(50); }
            }
            var users=mock(UserRepository.class);var ledger=mock(UserTokenRecordRepository.class);
            var properties=new UsageQuotaProperties();properties.getLlm().setInitTokens(50000);
            User user=new User();user.setId(1L);user.setWechatOpenId("local-test");
            when(users.findById(1L)).thenReturn(Optional.of(user));
            var tokens=new UserTokenService(redis,properties,ledger,mock(UserDailyChatCountRepository.class),users);
            assertEquals(0L,tokens.getLlmTokenBalance("1"));
            user.setInviteLlmTokens(10000L);
            assertEquals(10000L,tokens.getLlmTokenBalance("1"));
            assertEquals(10000L,tokens.getLlmTokenBalance("1"));
            assertEquals("0",redis.opsForValue().get("user:token:llm:1"));

            var docs=mock(DocumentToolUsageRepository.class);
            var charge=new DocumentToolUsage();charge.setId("local-doc");charge.setUserId("1");charge.setChargedLlmTokens(1500);
            when(docs.lockById("local-doc")).thenReturn(Optional.of(charge));
            var settlement=new DocumentChargeSettlement(docs,redis,tokens);
            settlement.settle("local-doc");
            assertEquals(10000L,charge.getBalanceBefore());assertEquals(8500L,charge.getBalanceAfter());
            assertEquals(8500L,tokens.getLlmTokenBalance("1"));
            charge.setSettled(false); // Redis receipt protects retry before the DB commit.
            settlement.settle("local-doc");
            assertEquals(8500L,tokens.getLlmTokenBalance("1"));
            tokens.addLlmTokens("1",20000);
            assertEquals(28500L,tokens.getLlmTokenBalance("1"));

            when(ledger.sumAmountByUserIdAndTokenTypeAndChangeType("1",UserTokenRecord.TokenType.LLM,UserTokenRecord.ChangeType.INCREASE)).thenReturn(20000L);
            when(ledger.sumAmountByUserIdAndTokenTypeAndChangeType("1",UserTokenRecord.TokenType.LLM,UserTokenRecord.ChangeType.CONSUME)).thenReturn(1500L);
            redis.delete("user:token:llm:1");
            assertEquals(28500L,tokens.getLlmTokenBalance("1"));
            assertEquals(28500L,tokens.getLlmTokenBalance("1"));
        } finally {
            factory.destroy();
            process.destroy();
            assertTrue(process.waitFor(5,TimeUnit.SECONDS), "temporary Redis must exit");
        }
    }
}
