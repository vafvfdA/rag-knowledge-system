package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import com.yizhaoqi.smartpai.repository.ChatAttachmentRepository;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ChatAttachmentServiceTest {
    @Test
    void remoteIdsAndOtherUsersFilesCannotBeUsedOrDeleted() {
        var repo = mock(ChatAttachmentRepository.class);
        var conversations = mock(ConversationService.class);
        var client = mock(DeepSeekAppsClient.class);
        var service = new ChatAttachmentService(repo, conversations, client, new DeepSeekAppsProperties(), mock(DeepSeekWebService.class));
        when(repo.findByUserIdAndConversationIdAndExpiresAtAfterOrderByExpiresAtAsc(anyString(), anyString(), any())).thenReturn(List.of());
        when(repo.findById("other-file")).thenReturn(Optional.empty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> service.resolve("1", "session", List.of("file-api-forged")));
        verify(conversations).validateConversationOwner(1L, "session");
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> service.delete("1", "other-file"));
        verifyNoInteractions(client);
    }
}
