package com.yizhaoqi.smartpai.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.Instant;

/** Paid request journal: no search terms, webpage body, file content, credentials, or signed URLs. */
@Data @Entity @Table(name="app_tool_calls",indexes={
    @Index(name="idx_app_call_reuse",columnList="reuse_key,created_at"),
    @Index(name="idx_app_call_pending",columnList="state,checked_at")})
public class AppToolCall {
    @Id @Column(length=36) private String id;
    @Column(length=64) private String userId;
    @Column(length=24) private String operation;
    @Column(length=24) private String state;
    @Column(name="reuse_key",length=64) private String reuseKey;
    @Column(length=64) private String purpose;
    @Column(length=128) private String remoteName;
    @Lob @Column(columnDefinition="TEXT") private String quoteJson;
    @Lob @Column(columnDefinition="TEXT") private String responseJson;
    @Column(name="created_at") private Instant createdAt;
    @Column(name="checked_at") private Instant checkedAt;
    private Instant expiresAt;
    private boolean retired;
}
