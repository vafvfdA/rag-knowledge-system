package com.yizhaoqi.smartpai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "deepseek.apps")
public class DeepSeekAppsProperties {
    private boolean enabled = true;
    private boolean safetyEnabled = true;
    private boolean ocrEnabled = true;
    private String baseUrl = "https://api.deepseek.com";
    private String apiKey = "";
    private String model = "deepseek-flash";
    private int timeoutSeconds = 30;
    private int fileTimeoutSeconds = 180;
    private int maxPageChars = 16000;
    private int maxAttachmentMb = 20;
    private int maxAttachments = 5;
    private int attachmentHours = 24;
    private int dailyToolRequests = 200;
    private int dailyUploads = 20;
}
