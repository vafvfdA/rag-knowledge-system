package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class LiteParseOcrAdapterServiceTest {
    @Test
    void convertsNormalizedCoordinatesAndKeepsReadingOrder() throws Exception {
        var ocr = mock(DeepSeekOcrService.class);
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(200, 400, BufferedImage.TYPE_INT_RGB), "png", out);
        var json = new ObjectMapper().createObjectNode();
        json.putArray("pages").addObject().put("text", "<｜ref｜>text<｜/ref｜><｜box｜>[[100, 200, 900, 300]]<｜/box｜>第一行\n<｜ref｜>title<｜/ref｜><｜box｜>[[0, 500, 1000, 600]]<｜/box｜>第二行");
        when(ocr.recognize(any())).thenReturn(json);
        var service = new LiteParseOcrAdapterService(ocr);
        var result = service.recognize(new MockMultipartFile("file", "page.png", "image/png", out.toByteArray()), "zh", "token");
        verify(ocr).verifyCallbackToken("token");
        var rows = (List<?>) result.get("results");
        assertEquals(2, rows.size());
        assertEquals("第一行", ((Map<?, ?>) rows.get(0)).get("text"));
        assertEquals(List.of(20.0, 80.0, 180.0, 120.0), ((Map<?, ?>) rows.get(0)).get("bbox"));
    }

    @Test
    void rejectsTruncatedPageAndUnauthenticatedCallback() throws Exception {
        var client = mock(DeepSeekAppsClient.class);
        var service = new DeepSeekOcrService(client);
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> service.verifyCallbackToken(null));
        service.verifyCallbackToken(service.callbackToken());
        when(client.ocr(any(), anyString())).thenReturn(new ObjectMapper().readTree("{\"pages\":[{\"text\":\"partial\",\"finish_reason\":\"length\"}]}"));
        assertThrows(IllegalStateException.class, () -> service.recognize(new byte[]{1}));
    }
}
