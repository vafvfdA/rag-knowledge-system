package com.yizhaoqi.smartpai.service.conflict;

/**
 * 文件向量化完成（首次入库或重试 / 重建单个文档）后发布，供冲突检测等后置任务订阅。
 * 同一文件可以被多个用户各自上传，userId 指明这次入库的是哪个上传者的那一份
 */
public record DocumentVectorizedEvent(String fileMd5, String userId) {
}
