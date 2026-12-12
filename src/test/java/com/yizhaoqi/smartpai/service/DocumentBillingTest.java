package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.config.DocumentBillingProperties;
import com.yizhaoqi.smartpai.repository.*;
import com.yizhaoqi.smartpai.model.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentBillingTest {
    @Test void toolPricesChargePerRequestAndPageWithFreeUserDataAndBalanceGate() {
        var rates=mock(DocumentChargeRateService.class);var tokens=mock(UserTokenService.class);
        when(rates.rate("12")).thenReturn(new BigDecimal("270000"));when(tokens.getLlmTokenBalance("12")).thenReturn(10000L);
        var service=new DocumentBillingService(mock(DocumentToolUsageRepository.class),new DocumentBillingProperties(),rates,tokens);
        for(String operation:List.of("SEARCH","FETCH")) {
            var row=service.quoteTool("id","12",operation,1,"web",Instant.now());
            assertEquals(1350,row.getChargedLlmTokens());assertEquals(1,row.getRequests());assertEquals(new BigDecimal("0.005000000"),row.getAmountCny());
        }
        assertEquals(1215,service.quoteTool("id","12","ATTACHMENT_PARSE",3,"a.pdf",Instant.now()).getChargedLlmTokens());
        var free=service.quoteTool("id","12","ATTACHMENT_PARSE",0,"a.txt",Instant.now());assertTrue(free.isSettled());assertEquals(0,free.getChargedLlmTokens());
        when(tokens.getLlmTokenBalance("12")).thenReturn(100L);
        assertThrows(com.yizhaoqi.smartpai.exception.InsufficientBalanceException.class,()->service.quoteTool("id","12","SEARCH",1,"web",Instant.now()));
    }
    @Test void reservesEmbeddingCostAndMarginFromPackageRevenue() {
        var packages=mock(RechargePackageRepository.class);var orders=mock(RechargeOrderRepository.class);
        var p=new RechargePackage();p.setPackagePrice(990L);p.setLlmToken(2_000_000L);p.setEmbeddingToken(1_000_000L);
        when(packages.findAllByEnabledTrueAndDeletedFalseOrderBySortOrderAsc()).thenReturn(List.of(p));
        var rates=new DocumentChargeRateService(packages,orders,new DocumentBillingProperties());
        assertEquals(new BigDecimal("270000"),rates.rate("12"));
        var historic=new RechargeOrder();historic.setAmount(500L);historic.setLlmToken(2_000_000L);historic.setEmbeddingToken(1_000_000L);
        when(orders.findByUserIdAndStatusOrderByCreatedAtDesc("12",RechargeOrder.OrderStatus.SUCCEED)).thenReturn(List.of(historic));
        assertEquals(new BigDecimal("572000"),rates.rate("12"));
        assertThrows(IllegalStateException.class,()->rates.rateFor(1L,20000L,1000000L));
    }
    @Test void ocrUsesPagesInsteadOfReportedTokensAndSnapshotsCharge() throws Exception {
        var repo=mock(DocumentToolUsageRepository.class);var rate=mock(DocumentChargeRateService.class);
        when(rate.rate("12")).thenReturn(new BigDecimal("270000"));
        var service=new DocumentBillingService(repo,new DocumentBillingProperties(),rate,mock(UserTokenService.class));
        service.record("id","12","md5","OCR","ocr",new ObjectMapper().readTree("{\"page_count\":2,\"usage\":{\"total_tokens\":999999}}"),Instant.parse("2026-11-14T02:00:00Z"));
        var capture=org.mockito.ArgumentCaptor.forClass(DocumentToolUsage.class);verify(repo).saveAndFlush(capture.capture());
        assertEquals(new BigDecimal("0.003000000"),capture.getValue().getAmountCny());
        assertEquals(810,capture.getValue().getChargedLlmTokens());
        assertFalse(capture.getValue().isSettled());
    }
    @Test void visionIncludesCacheHitDiscountAndOffPeakRates() throws Exception {
        var repo=mock(DocumentToolUsageRepository.class);var rate=mock(DocumentChargeRateService.class);
        when(rate.rate("12")).thenReturn(new BigDecimal("270000"));
        var service=new DocumentBillingService(repo,new DocumentBillingProperties(),rate,mock(UserTokenService.class));
        service.record("id","12","md5","VISION","flash",new ObjectMapper().readTree("{\"usage\":{\"prompt_tokens\":1000,\"prompt_cache_hit_tokens\":200,\"completion_tokens\":100}}"),Instant.parse("2026-11-14T02:00:00Z"));
        var capture=org.mockito.ArgumentCaptor.forClass(DocumentToolUsage.class);verify(repo).saveAndFlush(capture.capture());
        assertEquals(new BigDecimal("0.001204000"),capture.getValue().getAmountCny());
        assertEquals(326,capture.getValue().getChargedLlmTokens());
        when(repo.existsById("id")).thenReturn(true);clearInvocations(repo);
        service.record("id","12","md5","VISION","flash",null,Instant.now());verify(repo,never()).saveAndFlush(any());
    }
}
