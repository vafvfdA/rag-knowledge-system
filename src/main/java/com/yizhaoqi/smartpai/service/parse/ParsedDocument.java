package com.yizhaoqi.smartpai.service.parse;

import java.util.List;

/** 原文与模型生成的视觉描述分别存储；objectKey 只能在权限校验后由服务端读取。 */
public record ParsedDocument(String version, String sha256, List<Block> blocks) {
    public record Block(String text, Integer page, String kind, String objectKey) { }
    public record PageText(int page, String text) { }
}
