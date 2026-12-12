package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.ChunkInfoRepository;
import com.yizhaoqi.smartpai.repository.DocumentVectorRepository;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import com.yizhaoqi.smartpai.service.index.KnowledgeIndexNames;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 同一文件被多个用户各自上传：清理、删除只动当前上传者那一份，MinIO 合并文件按引用计数删除
 */
class DocumentServicePerUserIsolationTest {

    private final FileUploadRepository fileUploadRepository = mock(FileUploadRepository.class);
    private final DocumentVectorRepository documentVectorRepository = mock(DocumentVectorRepository.class);
    private final ChunkInfoRepository chunkInfoRepository = mock(ChunkInfoRepository.class);
    private final ElasticsearchService elasticsearchService = mock(ElasticsearchService.class);
    private final MinioClient minioClient = mock(MinioClient.class);
    private final DocumentService service = new DocumentService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "fileUploadRepository", fileUploadRepository);
        ReflectionTestUtils.setField(service, "documentVectorRepository", documentVectorRepository);
        ReflectionTestUtils.setField(service, "chunkInfoRepository", chunkInfoRepository);
        ReflectionTestUtils.setField(service, "elasticsearchService", elasticsearchService);
        ReflectionTestUtils.setField(service, "minioClient", minioClient);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", mock(StringRedisTemplate.class));

        FileUpload upload = new FileUpload();
        upload.setFileMd5("md5");
        upload.setUserId("u1");
        upload.setFileName("handbook.pdf");
        when(fileUploadRepository.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc("md5", "u1")).thenReturn(Optional.of(upload));
    }

    @Test
    void deleteOnlyRemovesRequestersCopyAndKeepsSharedMergedFile() throws Exception {
        // u2 也上传过同一文件
        when(fileUploadRepository.countByFileMd5("md5")).thenReturn(1L);

        service.deleteDocument("md5", "u1");

        verify(elasticsearchService).deleteByFileMd5AndUserId("md5", "u1");
        verify(documentVectorRepository).deleteByFileMd5AndUserId("md5", "u1");
        verify(chunkInfoRepository).deleteByFileMd5AndUserId("md5", "u1");
        verify(fileUploadRepository).deleteByFileMd5AndUserId("md5", "u1");
        verify(fileUploadRepository, never()).deleteByFileMd5(anyString());
        verify(chunkInfoRepository, never()).deleteByFileMd5(anyString());
        verify(minioClient, never()).removeObject(any());
    }

    @Test
    void lastUploaderDeletingRemovesMergedFile() throws Exception {
        when(fileUploadRepository.countByFileMd5("md5")).thenReturn(0L);

        service.deleteDocument("md5", "u1");

        ArgumentCaptor<RemoveObjectArgs> removed = ArgumentCaptor.forClass(RemoveObjectArgs.class);
        verify(minioClient).removeObject(removed.capture());
        assertEquals("merged/md5", removed.getValue().object());
    }

    @Test
    void clearBeforeReprocessingOnlyTouchesThatUploader() {
        service.clearIndexedData("md5", "u2");

        verify(elasticsearchService).deleteByFileMd5AndUserId(KnowledgeIndexNames.ALIAS, "md5", "u2");
        verify(documentVectorRepository).deleteByFileMd5AndUserId("md5", "u2");
    }

    @Test
    void artifactCleanupFailureKeepsSearchAndDatabaseRecordsForRetry() throws Exception {
        var artifacts = mock(com.yizhaoqi.smartpai.service.parse.ParseArtifactStore.class);
        ReflectionTestUtils.setField(service, "parseArtifacts", artifacts);
        doThrow(new java.io.IOException("storage unavailable")).when(artifacts).delete("u1", "md5");
        assertThrows(RuntimeException.class, () -> service.deleteDocument("md5", "u1"));
        verify(elasticsearchService, never()).deleteByFileMd5AndUserId(anyString(), anyString());
        verify(documentVectorRepository, never()).deleteByFileMd5AndUserId(anyString(), anyString());
        verify(fileUploadRepository, never()).deleteByFileMd5AndUserId(anyString(), anyString());
    }
}
