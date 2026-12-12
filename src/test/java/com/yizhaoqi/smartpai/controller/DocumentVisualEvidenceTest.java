package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.service.parse.KnowledgeVisualEvidenceService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentVisualEvidenceTest {
    @Test void preservesMissingForbiddenAndStorageFailureStatusesWithoutErrorForwarding() throws Exception {
        var service = mock(KnowledgeVisualEvidenceService.class);
        var controller = new DocumentController();
        ReflectionTestUtils.setField(controller, "visualEvidence", service);
        when(service.image("2", "1", "md5", 1))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .thenThrow(new java.io.IOException("storage unavailable"));
        for (int status : new int[]{404, 403, 502}) {
            var response = controller.visualEvidence("2", "1", "md5", 1);
            assertEquals(status, response.getStatusCode().value());
            assertEquals("private, no-store", response.getHeaders().getCacheControl());
            assertNull(response.getBody());
        }
    }
}
