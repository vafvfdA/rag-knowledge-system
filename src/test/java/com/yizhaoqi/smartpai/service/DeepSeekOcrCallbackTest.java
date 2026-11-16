package com.yizhaoqi.smartpai.service;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.service.parse.DocumentWorkContext;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class DeepSeekOcrCallbackTest {
    @Test void failedPageRejectsWholeJobAndIndependentJobsRemainIsolated() throws Exception {
        var ocr=new DeepSeekOcrService(mock(DeepSeekAppsClient.class));String first;
        try(var work=DocumentWorkContext.open("12","12","md5")) {first=ocr.callbackToken();}
        String second=ocr.callbackToken();
        assertEquals("12",ocr.callbackContext(first).owner());assertNull(ocr.callbackContext(second));
        ocr.callbackFailed(first,new IllegalStateException("upstream busy"));
        assertThrows(IOException.class,()->ocr.assertCallbackSucceeded(first));
        ocr.assertCallbackSucceeded(second);ocr.releaseCallback(first);
        assertThrows(RuntimeException.class,()->ocr.verifyCallbackToken(first));
    }
}
