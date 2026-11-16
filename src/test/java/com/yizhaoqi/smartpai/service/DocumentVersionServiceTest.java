package com.yizhaoqi.smartpai.service;
import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class DocumentVersionServiceTest {
    private final String oldMd5="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",nextMd5="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    @Test void pendingAndFailedVersionsNeverReplaceOldAndSuccessfulSwitchIsIdempotent() {
        var repo=mock(FileUploadRepository.class);var old=new FileUpload();old.setFileMd5(oldMd5);old.setUserId("12");old.setOrgTag("PRIVATE_12");old.setVectorizationStatus("COMPLETED");
        var fresh=new FileUpload();fresh.setFileMd5(nextMd5);fresh.setUserId("12");fresh.setPublic(true);
        when(repo.lockVersion(oldMd5,"12")).thenReturn(Optional.of(old));when(repo.lockVersion(nextMd5,"12")).thenReturn(Optional.of(fresh));
        when(repo.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(oldMd5,"12")).thenReturn(Optional.of(old));
        when(repo.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(nextMd5,"12")).thenReturn(Optional.of(fresh));
        var versions=new DocumentVersionService(repo);versions.prepare("12",nextMd5,oldMd5);
        assertFalse(fresh.isPublic());assertEquals("PRIVATE_12",fresh.getOrgTag());
        fresh.setVectorizationStatus("FAILED");assertFalse(versions.searchable("12",nextMd5));assertTrue(versions.searchable("12",oldMd5));
        assertThrows(RuntimeException.class,()->versions.activate("12",nextMd5));
        fresh.setVectorizationStatus("COMPLETED");versions.activate("12",nextMd5);versions.activate("12",nextMd5);
        assertTrue(versions.searchable("12",nextMd5));assertFalse(versions.searchable("12",oldMd5));
    }
    @Test void doesNotReplaceOtherOwnersOrAnAlreadySupersededVersion() {
        var repo=mock(FileUploadRepository.class);var versions=new DocumentVersionService(repo);
        assertThrows(RuntimeException.class,()->versions.prepare("other",nextMd5,oldMd5));
        var old=new FileUpload();old.setSupersededBy("another");var next=new FileUpload();
        when(repo.lockVersion(oldMd5,"12")).thenReturn(Optional.of(old));when(repo.lockVersion(nextMd5,"12")).thenReturn(Optional.of(next));
        assertThrows(RuntimeException.class,()->versions.prepare("12",nextMd5,oldMd5));verify(repo,never()).save(any());
    }
}
