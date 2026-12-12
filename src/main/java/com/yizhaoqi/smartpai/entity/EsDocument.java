package com.yizhaoqi.smartpai.entity;


import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * Elasticsearch存储的文档实体类
 * 包含文档内容和权限信息
 */
@Data
public class EsDocument {

    private String id;             // 文档唯一标识
    private String fileMd5;        // 文件指纹
    private Integer chunkId;       // 文本分块序号
    private String fileName;       // 文件名，单独参与关键词打分（标题性强的文档在对应提问下排得更前）
    private String textContent;    // 分块原文（展示、引用、证据片段只用这个字段）
    private String chunkContext;   // 上下文检索生成的分块说明，只参与 BM25 与 embedding，可为空
    private Integer pageNumber;    // PDF 页码
    private String anchorText;     // 页内定位锚点
    private float[] vector;        // 向量数据（768维）
    private String modelVersion;   // 向量生成模型版本
    private String userId;         // 上传用户ID
    private String orgTag;         // 组织标签
    // 字段名固定为 public（与 mapping、权限过滤一致）；不加注解时 Jackson 也会从 isPublic()/setPublic() 推出 public，
    // 这里显式写出来，避免以后改成包装类型 Boolean 时悄悄变成 isPublic
    @JsonProperty(FIELD_PUBLIC)
    private boolean isPublic;      // 是否公开

    /** ES 里的公开标记字段名 */
    public static final String FIELD_PUBLIC = "public";

    /**
     * 默认构造函数，用于Jackson反序列化
     */
    public EsDocument() {
    }

    /**
     * 完整构造函数，包含权限字段
     */
    public EsDocument(String id, String fileMd5, int chunkId, String content,
                     Integer pageNumber, String anchorText,
                     float[] vector, String modelVersion, 
                     String userId, String orgTag, boolean isPublic) {
        this(id, fileMd5, chunkId, content, null, pageNumber, anchorText, vector, modelVersion, userId, orgTag, isPublic);
    }

    /**
     * 带上下文说明的构造函数：textContent 保存原文，chunkContext 单独存放
     */
    public EsDocument(String id, String fileMd5, int chunkId, String content, String chunkContext,
                     Integer pageNumber, String anchorText,
                     float[] vector, String modelVersion,
                     String userId, String orgTag, boolean isPublic) {
        this.id = id;
        this.fileMd5 = fileMd5;
        this.chunkId = chunkId;
        this.textContent = content;
        this.chunkContext = chunkContext;
        this.pageNumber = pageNumber;
        this.anchorText = anchorText;
        this.vector = vector;
        this.modelVersion = modelVersion;
        this.userId = userId;
        this.orgTag = orgTag;
        this.isPublic = isPublic;
    }

    /**
     * ES 文档 ID：fileMd5_userId_chunkId。
     * 同一文件可以被多个用户各自上传，每个上传者一份独立的分块和索引，ID 带上 userId 才不会互相覆盖权限字段；
     * ID 固定不变，中途失败后重试写入会覆盖已写入的批次，不会产生重复文档
     */
    public static String idOf(String fileMd5, String userId, int chunkId) {
        return fileMd5 + "_" + userId + "_" + chunkId;
    }
}
