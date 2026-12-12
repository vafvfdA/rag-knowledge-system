package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.DocumentVector;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 分块按上传者隔离：同一文件被多个用户上传时各有一份分块，所有读写都要同时带上 fileMd5 和 userId
 */
public interface DocumentVectorRepository extends JpaRepository<DocumentVector, Long> {
    java.util.Optional<DocumentVector> findFirstByFileMd5AndUserIdAndChunkId(String fileMd5, String userId, Integer chunkId);
    // 按分块顺序查询某个上传者的全部分块
    List<DocumentVector> findByFileMd5AndUserIdOrderByChunkIdAsc(String fileMd5, String userId);

    // 分页读取分块，向量化时一批一批处理，不把整份文件的分块一次性读进内存
    Slice<DocumentVector> findByFileMd5AndUserIdOrderByChunkIdAsc(String fileMd5, String userId, Pageable pageable);

    // 按 chunkId 区间读取相邻分块：上下文检索取文档窗口、父子检索取父块都用它，避免整份文件读进内存
    List<DocumentVector> findByFileMd5AndUserIdAndChunkIdBetweenOrderByChunkIdAsc(String fileMd5, String userId,
                                                                                 Integer fromChunkId, Integer toChunkId);

    long countByFileMd5AndUserId(String fileMd5, String userId);

    long countByFileMd5AndUserIdAndPageNumberIsNotNull(String fileMd5, String userId);

    /**
     * 删除某个上传者的全部分块，不影响其他用户上传的同一文件
     */
    @Transactional
    @Modifying
    @Query(value = "DELETE FROM document_vectors WHERE file_md5 = ?1 AND user_id = ?2", nativeQuery = true)
    void deleteByFileMd5AndUserId(String fileMd5, String userId);
}
