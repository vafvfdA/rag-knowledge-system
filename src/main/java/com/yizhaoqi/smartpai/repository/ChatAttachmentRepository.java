package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.ChatAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface ChatAttachmentRepository extends JpaRepository<ChatAttachment, String> {
    List<ChatAttachment> findByUserIdAndConversationIdAndExpiresAtAfterOrderByExpiresAtAsc(String userId, String conversationId, Instant now);
    List<ChatAttachment> findTop100ByExpiresAtBefore(Instant now);
}
