package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import java.time.Instant;

@Data
@Entity
@Table(name = "chat_attachments", indexes = @Index(name = "idx_attachment_owner_session", columnList = "userId,conversationId"))
public class ChatAttachment {
    @Id @Column(length = 36) private String id;
    @Column(nullable = false, length = 64) private String userId;
    @Column(nullable = false, length = 64) private String conversationId;
    @Column(nullable = false, length = 128) private String remoteFileId;
    @Column(nullable = false) private String fileName;
    private long size;
    @Column(nullable = false, length = 32) private String purpose;
    @Column(nullable = false) private Instant expiresAt;
}
