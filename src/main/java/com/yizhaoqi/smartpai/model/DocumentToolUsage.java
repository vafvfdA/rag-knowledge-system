package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.Instant;

@Data @Entity @Table(name="document_tool_usage", indexes=@Index(name="idx_doc_usage_user_time",columnList="user_id,created_at"))
public class DocumentToolUsage {
    @Id @Column(length=64) private String id;
    @Column(name="user_id",nullable=false,length=64) private String userId;
    @Column(length=32) private String fileMd5;
    @Column(length=24) private String operation;
    @Column(length=128) private String model;
    @Column(length=128) private String upstreamId;
    private int pages;
    private Integer requests;
    @Column(length=200) private String referenceLabel;
    private long inputTokens;
    private long cachedInputTokens;
    private long outputTokens;
    @Column(precision=20,scale=9) private BigDecimal amountCny;
    @Column(length=64) private String priceVersion;
    @Column(length=512) private String rateSnapshot;
    private long chargedLlmTokens;
    @Column(precision=20,scale=4) private BigDecimal tokensPerCny;
    private Long balanceBefore;
    private Long balanceAfter;
    private boolean settled;
    @Column(name="created_at") private Instant createdAt;
}
