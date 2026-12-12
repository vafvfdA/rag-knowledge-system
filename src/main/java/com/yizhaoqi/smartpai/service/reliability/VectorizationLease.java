package com.yizhaoqi.smartpai.service.reliability;

import java.time.LocalDateTime;

/**
 * 一次向量化任务的认领凭证。claimedAt 是数据库里存下的认领时间，心跳和完成都用它做条件更新；
 * userId 是被认领的那条上传记录的上传者，分块和索引按它隔离（旧消息里没有 userId 时也能取到）
 */
public record VectorizationLease(Long fileUploadId, String fileMd5, String userId, LocalDateTime claimedAt) {
}
