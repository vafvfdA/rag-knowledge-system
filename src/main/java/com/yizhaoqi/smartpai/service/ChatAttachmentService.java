package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import com.yizhaoqi.smartpai.model.ChatAttachment;
import com.yizhaoqi.smartpai.repository.ChatAttachmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.Instant;
import java.time.Duration;
import java.util.*;

@Service
public class ChatAttachmentService {
    @org.springframework.beans.factory.annotation.Autowired
    private AppToolBillingService toolBilling;
    @org.springframework.beans.factory.annotation.Autowired
    private com.yizhaoqi.smartpai.service.parse.AttachmentPagePreparer pagePreparer;
    private final ChatAttachmentRepository repository;
    private final ConversationService conversations;
    private final DeepSeekAppsClient client;
    private final DeepSeekAppsProperties properties;
    private final DeepSeekWebService quota;

    public ChatAttachmentService(ChatAttachmentRepository repository, ConversationService conversations,
            DeepSeekAppsClient client, DeepSeekAppsProperties properties, DeepSeekWebService quota) {
        this.repository = repository; this.conversations = conversations; this.client = client;
        this.properties = properties; this.quota = quota;
    }

    public List<ChatAttachment> list(String userId, String conversationId) {
        conversations.validateConversationOwner(Long.parseLong(userId), conversationId);
        return repository.findByUserIdAndConversationIdAndExpiresAtAfterOrderByExpiresAtAsc(userId, conversationId, Instant.now());
    }

    public ChatAttachment upload(String userId, String conversationId, MultipartFile file, boolean richLayout) throws java.io.IOException {
        if (list(userId, conversationId).size() >= properties.getMaxAttachments())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前会话附件数量已达上限，请先移除附件");
        if (file.isEmpty() || file.getSize() > properties.getMaxAttachmentMb() * 1024L * 1024L)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件为空或超过 " + properties.getMaxAttachmentMb() + " MB");
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "attachment").replaceAll("[\\\\/\\r\\n]", "_");
        if (name.length() > 120) name = name.substring(name.length() - 120);
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String purpose;
        if (Set.of("txt", "md", "csv", "json", "xlsx", "xls").contains(ext)) purpose = "user_data";
        else if (Set.of("pdf", "doc", "docx", "ppt", "pptx", "png", "jpg", "jpeg", "webp", "gif", "bmp", "tiff").contains(ext))
            purpose = richLayout ? "rich_layout_recognition" : "text_recognition";
        else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持此附件格式");
        quota.reserve(userId, true);
        byte[] bytes=file.getBytes();
        var prepared=pagePreparer.prepare(bytes,ext,purpose);
        var uploaded=toolBilling.upload(userId,conversationId,name,purpose,
                com.yizhaoqi.smartpai.service.parse.DocumentComputationCache.hash(bytes),prepared);
        var remote=uploaded.remote();
        String remoteId = remote.path("id").asText("");
        if (remoteId.isBlank()) throw new IllegalStateException("附件解析未返回文件 ID");
        ChatAttachment attachment = new ChatAttachment();
        var existing=repository.findById(uploaded.callId());
        if(existing.isPresent())return existing.get();
        attachment.setId(uploaded.callId()); attachment.setUserId(userId);
        attachment.setConversationId(conversationId); attachment.setRemoteFileId(remoteId);
        attachment.setFileName(name); attachment.setSize(file.getSize()); attachment.setPurpose(purpose);
        attachment.setExpiresAt(remote.has("expires_at")?Instant.ofEpochSecond(remote.path("expires_at").asLong())
                :Instant.ofEpochSecond(remote.path("created_at").asLong(Instant.now().getEpochSecond())).plus(Duration.ofHours(properties.getAttachmentHours())));
        // 保存失败仍保留已计费的远端结果；下次使用同一任务重建附件，不能再付费上传。
        return repository.save(attachment);
    }

    public List<ChatAttachment> resolve(String userId, String conversationId, List<String> ids) {
        List<ChatAttachment> available = list(userId, conversationId);
        if (ids.size() > properties.getMaxAttachments()) throw new IllegalArgumentException("附件数量过多");
        List<ChatAttachment> selected = new ArrayList<>();
        for (String id : new LinkedHashSet<>(ids)) {
            selected.add(available.stream().filter(a -> a.getId().equals(id)).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件已过期、已移除或不属于当前会话")));
        }
        return selected;
    }

    public void delete(String userId, String id) {
        ChatAttachment a = repository.findById(id).filter(item -> item.getUserId().equals(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "附件不存在"));
        client.deleteFile(a.getRemoteFileId());
        toolBilling.retire(id,userId);
        repository.delete(a);
    }

    @Scheduled(fixedDelay = 3600000)
    public void expire() {
        // 上游也设置 expires_after；本地清理失败不影响远端到期删除。
        repository.deleteAll(repository.findTop100ByExpiresAtBefore(Instant.now()));
    }

    public Map<String, Object> view(ChatAttachment a) {
        return Map.of("id", a.getId(), "fileName", a.getFileName(), "size", a.getSize(),
                "purpose", a.getPurpose(), "expiresAt", a.getExpiresAt().toString());
    }
}
