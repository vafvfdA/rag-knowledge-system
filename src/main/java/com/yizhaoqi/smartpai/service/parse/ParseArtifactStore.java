package com.yizhaoqi.smartpai.service.parse;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.minio.*;
import io.minio.errors.ErrorResponseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.io.*;
import java.time.Duration;
import java.util.*;

@Service
public class ParseArtifactStore {
    private final MinioClient minio;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    @Value("${minio.bucketName:uploads}") private String bucket;
    public ParseArtifactStore(MinioClient minio, StringRedisTemplate redis, ObjectMapper mapper) {
        this.minio = minio; this.redis = redis; this.mapper = mapper;
    }
    public static String root(String owner, String md5) {
        if (owner == null || !owner.matches("[A-Za-z0-9_-]+") || md5 == null || !md5.matches("[a-fA-F0-9]{32}"))
            throw new IllegalArgumentException("无效解析文件标识");
        return "parsed/" + owner + "/" + md5 + "/";
    }
    public AutoCloseable lock(String owner, String md5) {
        String key = "parse:lock:" + root(owner, md5), token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, Duration.ofMinutes(30))))
            throw new IllegalStateException("文档正在解析或清理，请稍后重试");
        return () -> redis.execute(new DefaultRedisScript<>(
                "if redis.call('GET',KEYS[1])==ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end", Long.class), List.of(key), token);
    }
    public <T> T read(String key, Class<T> type) throws IOException {
        byte[] bytes = bytes(key);
        return bytes == null ? null : mapper.readValue(bytes, type);
    }
    public byte[] bytes(String key) throws IOException {
        try (var stream = minio.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build())) {
            return stream.readAllBytes();
        } catch (ErrorResponseException e) {
            if ("NoSuchKey".equals(e.errorResponse().code())) return null;
            throw new IOException("读取文档解析产物失败", e);
        } catch (Exception e) { throw new IOException("读取文档解析产物失败", e); }
    }
    public void json(String key, Object value) throws IOException { put(key, mapper.writeValueAsBytes(value), "application/json"); }
    public void put(String key, byte[] bytes, String type) throws IOException {
        try {
            minio.putObject(PutObjectArgs.builder().bucket(bucket).object(key).contentType(type)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1).build());
        } catch (Exception e) { throw new IOException("保存文档解析产物失败", e); }
    }
    public void delete(String owner, String md5) throws IOException {
        try (var ignored = lock(owner, md5)) {
            for (var item : minio.listObjects(ListObjectsArgs.builder().bucket(bucket).prefix(root(owner, md5)).recursive(true).build()))
                minio.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(item.get().objectName()).build());
        } catch (Exception e) { throw new IOException("清理文档解析产物失败，请重试删除", e); }
    }
    public List<String> keys(String prefix) throws Exception {
        List<String> keys=new ArrayList<>();
        for(var item:minio.listObjects(ListObjectsArgs.builder().bucket(bucket).prefix(prefix).recursive(true).build())) keys.add(item.get().objectName());
        return keys;
    }
    public void remove(String key) throws Exception {
        minio.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
    }
}
