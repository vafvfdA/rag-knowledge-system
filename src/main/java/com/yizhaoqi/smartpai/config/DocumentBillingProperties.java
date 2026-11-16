package com.yizhaoqi.smartpai.config;

import lombok.Data;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data @Component @ConfigurationProperties("document.billing")
public class DocumentBillingProperties {
    private BigDecimal ocrPerThousandPages = new BigDecimal("1.5");
    private BigDecimal searchPerThousandRequests = new BigDecimal("5");
    private BigDecimal fetchPerThousandRequests = new BigDecimal("5");
    private BigDecimal attachmentPerThousandPages = new BigDecimal("1.5");
    private BigDecimal visionInputPerMillion = new BigDecimal("2");
    private BigDecimal visionCachedInputPerMillion = new BigDecimal("0.04");
    private BigDecimal visionOutputPerMillion = new BigDecimal("8");
    private String priceVersion = "deepseek-2026-11-14";
    private Set<String> holidays = Set.of();
    // External cost and user charging are distinct; never silently choose an exchange rate.
    private boolean debitLlmBalance = true;
    private BigDecimal llmTokensPerCny;
    private BigDecimal usableRevenueFraction = new BigDecimal("0.8");
    private BigDecimal embeddingCnyPerMillion = new BigDecimal("0.5");
}
