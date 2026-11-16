package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import com.yizhaoqi.smartpai.service.ChatAttachmentService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatAttachmentController {
    private final ChatAttachmentService attachments;
    private final DeepSeekAppsProperties properties;
    public ChatAttachmentController(ChatAttachmentService attachments, DeepSeekAppsProperties properties) {
        this.attachments = attachments; this.properties = properties;
    }
    @GetMapping("/capabilities")
    public Map<String, Object> capabilities() {
        return response(Map.of("enabled", properties.isEnabled(), "safetyEnabled", properties.isSafetyEnabled(),
                "maxAttachmentMb", properties.getMaxAttachmentMb(), "maxAttachments", properties.getMaxAttachments(),
                "attachmentHours", properties.getAttachmentHours()));
    }
    @GetMapping("/attachments")
    public Map<String, Object> list(@RequestAttribute("userId") String userId, @RequestParam String conversationId) {
        return response(attachments.list(userId, conversationId).stream().map(attachments::view).toList());
    }
    @PostMapping("/attachments")
    public Map<String, Object> upload(@RequestAttribute("userId") String userId, @RequestParam String conversationId,
            @RequestParam MultipartFile file, @RequestParam(defaultValue = "true") boolean richLayout) throws java.io.IOException {
        return response(attachments.view(attachments.upload(userId, conversationId, file, richLayout)));
    }
    @DeleteMapping("/attachments/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") String userId, @PathVariable String id) {
        attachments.delete(userId, id);
        return response(Map.of("deleted", true));
    }
    private Map<String, Object> response(Object data) { return Map.of("code", 200, "message", "success", "data", data); }
}
