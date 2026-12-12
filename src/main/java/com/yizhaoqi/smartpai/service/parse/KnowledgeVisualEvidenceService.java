package com.yizhaoqi.smartpai.service.parse;

import com.yizhaoqi.smartpai.entity.SearchResult;
import com.yizhaoqi.smartpai.model.DocumentVector;
import com.yizhaoqi.smartpai.repository.*;
import com.yizhaoqi.smartpai.service.OrgTagCacheService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.util.*;

@Service
public class KnowledgeVisualEvidenceService {
    private final DocumentVectorRepository chunks;
    private final FileUploadRepository files;
    private final UserRepository users;
    private final OrgTagCacheService tags;
    private final ParseArtifactStore store;
    public KnowledgeVisualEvidenceService(DocumentVectorRepository chunks, FileUploadRepository files,
            UserRepository users, OrgTagCacheService tags, ParseArtifactStore store) {
        this.chunks = chunks; this.files = files; this.users = users; this.tags = tags; this.store = store;
    }
    public void enrich(String requester, SearchResult result) {
        DocumentVector chunk = authorized(requester, result.getUserId(), result.getFileMd5(), result.getChunkId());
        if (chunk == null) return;
        result.setEvidenceType(chunk.getEvidenceType());
        if (chunk.getVisualObjectKey() != null) result.setVisualUrl("/documents/visual-evidence?owner=" + result.getUserId()
                + "&fileMd5=" + result.getFileMd5() + "&chunkId=" + result.getChunkId());
    }
    public byte[] image(String requester, String owner, String md5, int chunkId) throws IOException {
        DocumentVector chunk = authorized(requester, owner, md5, chunkId);
        if (chunk == null || chunk.getVisualObjectKey() == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图像证据不存在或已删除");
        String key = chunk.getVisualObjectKey();
        if (!key.startsWith(ParseArtifactStore.root(owner, md5)) || !key.endsWith(".png"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图像证据不存在");
        byte[] bytes = store.bytes(key);
        if (bytes == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图像证据已清理，请重建索引");
        return bytes;
    }
    private DocumentVector authorized(String requester, String owner, String md5, Integer chunkId) {
        var file = files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "文档不存在"));
        var user = users.findById(Long.parseLong(requester))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "用户不存在"));
        if (!requester.equals(owner) && !file.isPublic()
                && !tags.getUserEffectiveOrgTags(user.getUsername()).contains(file.getOrgTag()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权读取此文档的图像证据");
        return chunks.findFirstByFileMd5AndUserIdAndChunkId(md5, owner, chunkId).orElse(null);
    }
}
