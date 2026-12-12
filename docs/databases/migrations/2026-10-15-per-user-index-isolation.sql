-- 同一文件被多个用户上传时，分块和索引按上传者隔离
--
-- 问题：ES 文档 ID 是 fileMd5_chunkId，document_vectors 唯一键是 (file_md5, chunk_id)，清理和删除都只按 file_md5。
-- 第二个用户处理同一文件时会先删掉第一个用户的分块和索引，再用自己的 userId、orgTag、public 写一份；
-- 任何一个用户删除文档，又会把所有用户的分块、索引、上传记录和 MinIO 合并文件一起删掉。
--
-- 修复后：ES 文档 ID 改为 fileMd5_userId_chunkId，document_vectors 唯一键改为 (file_md5, user_id, chunk_id)，
-- 清理、删除、重建都同时带上 fileMd5 和 userId；MinIO 合并文件仍按 MD5 共用一份，最后一个上传者删除时才删。
--
-- 应用启动时会自动完成第 1 步（ddl-auto=update 建新唯一键，LegacySchemaMigration 删旧唯一键），
-- 这里给出完整的手工版本。执行前请先备份，所有语句可重复执行（重复执行时 ADD/DROP 报已存在 / 不存在可忽略）。

-- 1. document_vectors：先建新唯一键，再删旧唯一键（旧键比新键严格，已有数据一定满足新键）
ALTER TABLE document_vectors ADD UNIQUE KEY uk_document_vectors_md5_user_chunk (file_md5, user_id, chunk_id);
ALTER TABLE document_vectors DROP INDEX uk_document_vectors_md5_chunk;

-- 2. 找出被别人覆盖掉的上传记录：上传已完成，但 document_vectors 里没有这个上传者的分块。
--    升级前同一文件只会保留最后一个处理者的分块和 ES 文档，其余上传者的记录都属于这一类
SELECT f.id, f.file_md5, f.user_id, f.file_name, f.vectorization_status
FROM file_upload f
WHERE f.status = 1
  AND NOT EXISTS (
      SELECT 1 FROM document_vectors dv
      WHERE dv.file_md5 = f.file_md5 AND dv.user_id = f.user_id
  )
  AND EXISTS (
      SELECT 1 FROM file_upload other
      WHERE other.file_md5 = f.file_md5 AND other.user_id <> f.user_id
  );

-- 3. 把第 2 步查到的记录标记为向量化失败，文档列表里会出现"重试向量化"入口；
--    上传者本人或管理员点击重试（POST /api/v1/documents/{fileMd5}/vectorization/retry）即可按自己的权限重新入库。
--    MySQL 不允许 UPDATE 的子查询直接读被更新的表，这里用派生表
UPDATE file_upload f
JOIN (
    SELECT file_md5 FROM file_upload GROUP BY file_md5 HAVING COUNT(DISTINCT user_id) > 1
) shared ON shared.file_md5 = f.file_md5
LEFT JOIN (
    SELECT DISTINCT file_md5, user_id FROM document_vectors
) dv ON dv.file_md5 = f.file_md5 AND dv.user_id = f.user_id
SET f.vectorization_status = 'FAILED',
    f.vectorization_error_message = '同一文件曾被其他用户上传，旧版本覆盖了本条记录的索引，请重试向量化'
WHERE f.status = 1
  AND dv.file_md5 IS NULL;

-- 4. Elasticsearch 不需要迁移数据：
--    a. 旧文档 ID 是 fileMd5_chunkId，新写入的是 fileMd5_userId_chunkId。清理和删除都按 fileMd5 + userId 查询删除，
--       旧 ID 的文档同样能删掉，不会和新文档重复；想统一 ID 格式，可跑一次知识库全量重建
--       （POST /api/v1/admin/knowledge-index/rebuild，写入新版本索引后切换别名，旧索引保留用于回滚）。
--    b. 公开标记字段统一为 public：旧代码一直按 public 写入和过滤，旧索引里 public 已由动态映射建成 boolean，
--       mapping 模板里多余的 isPublic 字段没有数据，保留不影响检索。
