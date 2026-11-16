package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import com.yizhaoqi.smartpai.exception.CustomException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import java.util.*;

@Service
public class DocumentVersionService {
    private final FileUploadRepository files;
    public DocumentVersionService(FileUploadRepository files) {this.files=files;}
    @Transactional
    public void prepare(String owner,String next,String previous) {
        if(previous==null||previous.isBlank()) return;
        if(!previous.matches("[a-fA-F0-9]{32}")||previous.equals(next)) throw conflict("文件内容未变化，无需更新");
        var old=files.lockVersion(previous,owner).orElseThrow(()->conflict("待更新文档不存在或不属于当前用户"));
        var fresh=files.lockVersion(next,owner).orElseThrow(()->conflict("新文件不存在"));
        if(old.getSupersededBy()!=null||!FileUpload.VECTORIZATION_STATUS_COMPLETED.equals(old.getVectorizationStatus()))
            throw conflict("旧版本不是可更新的当前版本");
        if(fresh.getStatus()!=FileUpload.STATUS_UPLOADING && !previous.equals(fresh.getReplacesMd5()))
            throw conflict("该文件已独立入库，请选择新的版本文件");
        if(fresh.getReplacesMd5()!=null&&!previous.equals(fresh.getReplacesMd5()))throw conflict("新版本已关联其他文档");
        fresh.setReplacesMd5(previous);fresh.setOrgTag(old.getOrgTag());fresh.setPublic(old.isPublic());files.save(fresh);
    }
    @Transactional
    public void activate(String owner,String md5) {
        var fresh=files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,owner).orElseThrow();
        if(fresh.getReplacesMd5()==null)return;
        var old=files.lockVersion(fresh.getReplacesMd5(),owner).orElseThrow(()->conflict("更新期间原文档已删除"));
        if(md5.equals(old.getSupersededBy()))return;
        if(old.getSupersededBy()!=null)throw conflict("另一个新版本已先完成，请基于最新版本更新");
        if(!FileUpload.VECTORIZATION_STATUS_COMPLETED.equals(fresh.getVectorizationStatus()))throw conflict("新版本尚未完成");
        old.setSupersededBy(md5);files.save(old);
    }
    public boolean searchable(String owner,String md5) {
        var f=files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,owner).orElse(null);
        if(f==null||f.getSupersededBy()!=null)return false;
        if(f.getReplacesMd5()==null)return true;
        return FileUpload.VECTORIZATION_STATUS_COMPLETED.equals(f.getVectorizationStatus())
                && files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(f.getReplacesMd5(),owner)
                    .map(old->md5.equals(old.getSupersededBy())).orElse(false);
    }
    private CustomException conflict(String message) {return new CustomException(message,HttpStatus.CONFLICT);}
}
