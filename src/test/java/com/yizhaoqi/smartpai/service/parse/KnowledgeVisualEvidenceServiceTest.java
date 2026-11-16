package com.yizhaoqi.smartpai.service.parse;

import com.yizhaoqi.smartpai.model.*;
import com.yizhaoqi.smartpai.repository.*;
import com.yizhaoqi.smartpai.service.OrgTagCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KnowledgeVisualEvidenceServiceTest {
    @Test void deniesImageAfterPermissionRevocationEvenWhenChunkStillExists() throws Exception {
        var chunks=mock(DocumentVectorRepository.class);var files=mock(FileUploadRepository.class);
        var users=mock(UserRepository.class);var tags=mock(OrgTagCacheService.class);var store=mock(ParseArtifactStore.class);
        String md5="0123456789abcdef0123456789abcdef";
        var file=new FileUpload();file.setUserId("1");file.setOrgTag("PRIVATE_1");file.setPublic(false);
        var user=new User();user.setId(2L);user.setUsername("outsider");
        when(files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,"1")).thenReturn(Optional.of(file));
        when(users.findById(2L)).thenReturn(Optional.of(user));when(tags.getUserEffectiveOrgTags("outsider")).thenReturn(List.of());
        var service=new KnowledgeVisualEvidenceService(chunks,files,users,tags,store);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.image("2","1",md5,1)).getStatusCode().value());
        verifyNoInteractions(chunks,store);
        when(files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,"1")).thenReturn(Optional.empty());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.image("2","1",md5,1)).getStatusCode().value());
        verifyNoInteractions(store);
    }
    @Test void preventsObjectKeyEscapingOwnerNamespace() throws Exception {
        var chunks=mock(DocumentVectorRepository.class);var files=mock(FileUploadRepository.class);
        var users=mock(UserRepository.class);var tags=mock(OrgTagCacheService.class);var store=mock(ParseArtifactStore.class);
        String md5="0123456789abcdef0123456789abcdef";
        var file=new FileUpload();file.setUserId("1");var user=new User();user.setId(1L);
        when(files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,"1")).thenReturn(Optional.of(file));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        var chunk=new DocumentVector();chunk.setVisualObjectKey("parsed/2/"+md5+"/page.png");
        when(chunks.findFirstByFileMd5AndUserIdAndChunkId(md5,"1",1)).thenReturn(Optional.of(chunk));
        var service=new KnowledgeVisualEvidenceService(chunks,files,users,tags,store);
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.image("1","1",md5,1)).getStatusCode().value());
        verifyNoInteractions(store);
    }
}
