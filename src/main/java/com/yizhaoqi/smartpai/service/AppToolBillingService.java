package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.*;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import com.yizhaoqi.smartpai.model.*;
import com.yizhaoqi.smartpai.repository.AppToolCallRepository;
import com.yizhaoqi.smartpai.service.parse.*;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import java.nio.charset.StandardCharsets;

@Service
public class AppToolBillingService {
    private static final List<String> PENDING=List.of("STARTED","UNKNOWN","SUCCEEDED");
    private final AppToolCallRepository calls;
    private final DocumentBillingService billing;
    private final DocumentChargeSettlement settlement;
    private final ParseArtifactStore store;
    private final ObjectMapper mapper;
    private final DeepSeekAppsClient client;
    private final DeepSeekAppsProperties properties;
    public AppToolBillingService(AppToolCallRepository calls,DocumentBillingService billing,DocumentChargeSettlement settlement,
            ParseArtifactStore store,ObjectMapper mapper,DeepSeekAppsClient client,DeepSeekAppsProperties properties) {
        this.calls=calls;this.billing=billing;this.settlement=settlement;this.store=store;
        this.mapper=mapper;this.client=client;this.properties=properties;
    }
    public JsonNode web(String user,String operation,Supplier<JsonNode> invoke) {
        AppToolCall call=create(user,operation,1,"SEARCH".equals(operation)?"联网搜索":"网页抓取",null,null,null);
        JsonNode result;
        try {result=invoke.get();}
        catch(RuntimeException e) {failed(call,e);throw e;}
        boolean billable="SEARCH".equals(operation)?result.path("results").isArray()&&!result.path("results").isEmpty()
                :!result.path("content").asText().isBlank();
        // 先按上游结果判断费用，再由业务层过滤无效链接/截断正文。
        if(billable)confirm(call,mapper.createObjectNode());
        else {call.setState("FREE");calls.saveAndFlush(call);}
        return result;
    }
    public record Uploaded(String callId,JsonNode remote) { }
    public Uploaded upload(String user,String conversation,String name,String purpose,String fingerprint,
            AttachmentPagePreparer.Prepared prepared) {
        String key=DocumentComputationCache.hash((user+"\n"+conversation+"\n"+purpose+"\n"+fingerprint).getBytes(StandardCharsets.UTF_8));
        try(var lock=store.lock(user,key.substring(0,32))) {
            var previous=calls.findFirstByReuseKeyAndRetiredFalseOrderByCreatedAtDesc(key).orElse(null);
            if(previous!=null&&previous.getExpiresAt().isAfter(Instant.now())&&!Set.of("FAILED","FREE").contains(previous.getState())) {
                refresh(previous);
                if(!"BILLED".equals(previous.getState()))throw new IllegalStateException("附件上传结果正在确认，请稍后重试；不会重复上传或扣款");
                return new Uploaded(previous.getId(),mapper.readTree(previous.getResponseJson()));
            }
            var call=create(user,"ATTACHMENT_PARSE",prepared.pages(),name,key,purpose,prepared.extension());
            JsonNode remote;
            try {remote=client.uploadFile(prepared.bytes(),call.getRemoteName(),purpose);}
            catch(RuntimeException e) {failed(call,e);throw e;}
            if(remote.path("id").asText().isBlank()) {
                call.setState("UNKNOWN");calls.saveAndFlush(call);throw new IllegalStateException("附件上传结果待确认");
            }
            confirm(call,remote);return new Uploaded(call.getId(),remote);
        } catch(RuntimeException e) {throw e;}
        catch(Exception e) {throw new IllegalStateException("附件账单暂未结算，请稍后重试",e);}
    }
    private AppToolCall create(String user,String operation,int units,String label,String reuse,String purpose,String ext) {
        try {
            var call=new AppToolCall();call.setId(UUID.randomUUID().toString());call.setUserId(user);call.setOperation(operation);
            call.setCreatedAt(Instant.now());call.setCheckedAt(call.getCreatedAt());call.setState("STARTED");call.setReuseKey(reuse);
            call.setExpiresAt(call.getCreatedAt().plus(Duration.ofHours(properties.getAttachmentHours())));call.setPurpose(purpose);
            if(ext!=null)call.setRemoteName("paismart-"+call.getId()+"."+ext);
            call.setQuoteJson(mapper.writeValueAsString(billing.quoteTool(call.getId(),user,operation,units,label,call.getCreatedAt())));
            return calls.saveAndFlush(call); // 必须先持久化身份与价格，才能发起付费请求。
        } catch(RuntimeException e) {throw e;}
        catch(Exception e) {throw new IllegalStateException("保存工具计费任务失败",e);}
    }
    private void failed(AppToolCall call,RuntimeException error) {
        // HTTP 失败不收费。网络断开/进程退出不能推断为云端失败，保留待核对记录。
        call.setState(error instanceof ResponseStatusException?"FAILED":"UNKNOWN");
        calls.saveAndFlush(call);
    }
    private String receipt(AppToolCall call) {return "tool-receipts/"+call.getId()+".json";}
    private void confirm(AppToolCall call,JsonNode metadata) {
        try {
            // 双存储恢复：数据库不可用时保留成功收据，不再次调用上游。
            try {store.json(receipt(call),metadata);}catch(Exception ignored) { /* DB remains the primary durable journal. */ }
            call.setResponseJson(mapper.writeValueAsString(metadata));call.setState("SUCCEEDED");calls.saveAndFlush(call);
            settle(call);
        } catch(RuntimeException e) {throw e;}
        catch(Exception e) {throw new IllegalStateException("工具已完成，账单等待恢复",e);}
    }
    private void settle(AppToolCall call) throws Exception {
        var row=mapper.readValue(call.getQuoteJson(),DocumentToolUsage.class);
        var response=mapper.readTree(call.getResponseJson());row.setUpstreamId(response.path("id").asText(""));
        billing.recordTool(row);settlement.settle(row.getId());
        call.setState("BILLED");calls.saveAndFlush(call);
        try {store.remove(receipt(call));}catch(Exception ignored) { /* safe to remove on later housekeeping */ }
    }
    private void refresh(AppToolCall call) throws Exception {
        if("BILLED".equals(call.getState()))return;
        if("SUCCEEDED".equals(call.getState())) {settle(call);return;}
        JsonNode saved=store.read(receipt(call),JsonNode.class);
        if(saved!=null) {confirm(call,saved);return;}
        if("ATTACHMENT_PARSE".equals(call.getOperation())&&call.getExpiresAt().isAfter(Instant.now())) {
            // 仅查询本任务唯一远端文件名；不重复上传。分页上限防止恢复作业占满服务。
            String after=null;
            for(int page=0;page<3;page++) {
                var list=client.listFiles(call.getPurpose(),after);
                for(var item:list.path("data")) {
                    if(call.getRemoteName().equals(item.path("filename").asText())&&call.getPurpose().equals(item.path("purpose").asText())) {
                        confirm(call,item);return;
                    }
                }
                if(!list.path("has_more").asBoolean())break;
                after=list.path("last_id").asText();if(after.isBlank())break;
            }
        }
        call.setState("UNKNOWN");call.setCheckedAt(Instant.now());calls.saveAndFlush(call);
    }
    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void recover() {
        for(var call:calls.findTop100ByStateInOrderByCheckedAtAsc(PENDING)) {
            if(call.getCreatedAt().isAfter(Instant.now().minusSeconds(properties.getFileTimeoutSeconds()+30L)))continue;
            String hash=call.getReuseKey()!=null?call.getReuseKey():DocumentComputationCache.hash(call.getId().getBytes(StandardCharsets.UTF_8));
            try(var lock=store.lock(call.getUserId(),hash.substring(0,32))) {
                call=calls.findById(call.getId()).orElseThrow();refresh(call);
            } catch(Exception e) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("工具费用等待核对: {}",call.getId());
                // 轮转失败任务，避免前 100 条故障记录挡住后续成功调用的补账。
                try {calls.touch(call.getId(),Instant.now());}catch(Exception ignored) { }
            }
        }
    }
    public void retire(String id,String user) {
        calls.findById(id).filter(c->user.equals(c.getUserId())).ifPresent(c->{c.setRetired(true);calls.saveAndFlush(c);});
    }
    public List<Map<String,Object>> pending(String user) {
        return calls.findTop100ByUserIdAndStateInOrderByCreatedAtDesc(user,PENDING).stream().map(c->Map.<String,Object>of(
                "id",c.getId(),"operation",c.getOperation(),"createdAt",c.getCreatedAt(),"state",c.getState())).toList();
    }
}
