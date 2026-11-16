package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** 把 DeepSeek 0–1000 归一化坐标转换为 LiteParse 所需的像素坐标。 */
@Service
public class LiteParseOcrAdapterService {
    private final DeepSeekOcrService ocr;
    private static final Pattern BLOCK = Pattern.compile(
            "<｜ref｜>(.*?)<｜/ref｜>\\s*<｜box｜>\\s*\\[\\[([0-9.]+),\\s*([0-9.]+),\\s*([0-9.]+),\\s*([0-9.]+)\\]\\]\\s*<｜/box｜>(.*?)(?=<｜ref｜>|\\z)", Pattern.DOTALL);
    public LiteParseOcrAdapterService(DeepSeekOcrService ocr) { this.ocr = ocr; }

    public Map<String, Object> recognize(MultipartFile file, String language, String token) throws IOException {
        ocr.verifyCallbackToken(token);
        try(var work=com.yizhaoqi.smartpai.service.parse.DocumentWorkContext.open(ocr.callbackContext(token))) {
            return recognizeImage(file);
        } catch(IOException|RuntimeException e) {
            ocr.callbackFailed(token,e);throw e;
        }
    }
    private Map<String,Object> recognizeImage(MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 20 * 1024 * 1024) throw new IllegalArgumentException("OCR 图片为空或过大");
        byte[] bytes = file.getBytes();
        var image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null) throw new IllegalArgumentException("OCR 回调需要可解码的页面图片");
        List<Map<String, Object>> results = new ArrayList<>();
        for (JsonNode page : ocr.recognize(bytes).path("pages")) {
            String raw = page.path("text").asText("");
            var matcher = BLOCK.matcher(raw);
            int before = results.size();
            while (matcher.find()) {
                String text = matcher.group(6).trim();
                if (text.isEmpty()) text = matcher.group(1).trim();
                if (text.isEmpty()) continue;
                List<Double> bbox = List.of(coordinate(matcher.group(2), image.getWidth()),
                        coordinate(matcher.group(3), image.getHeight()), coordinate(matcher.group(4), image.getWidth()),
                        coordinate(matcher.group(5), image.getHeight()));
                results.add(Map.of("text", text, "bbox", bbox, "confidence", 1.0));
            }
            if (results.size() == before && !raw.isBlank()) {
                results.add(Map.of("text", raw.replaceAll("<｜[^>]+>", "").trim(),
                        "bbox", List.of(0.0, 0.0, (double) image.getWidth(), (double) image.getHeight()), "confidence", 1.0));
            }
        }
        return Map.of("results", results);
    }
    private double coordinate(String value, int size) {
        return Math.max(0, Math.min(1000, Double.parseDouble(value))) * size / 1000.0;
    }
}
