package com.yizhaoqi.smartpai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties("file.parsing.artifacts")
public class KnowledgeParsingProperties {
    private boolean enabled = true;
    private String version = "visual-v1";
    private int maxFileMb = 100;
    private int maxPages = 200;
    private int maxVisualPages = 32;
    private int maxTextChars = 8_000_000;
    private int maxAnswerImages = 3;
    private int renderDpi = 120;
    private String officeCommand = "soffice";
}
