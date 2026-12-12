package com.yizhaoqi.smartpai.service.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.yizhaoqi.smartpai.service.DocumentBillingService;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** Content-addressed results shared only by one owner. Each live document holds a reference. */
@Service
public class DocumentComputationCache {
    private final ParseArtifactStore store;
    private final DocumentBillingService billing;
    @org.springframework.beans.factory.annotation.Autowired
    private com.yizhaoqi.smartpai.service.DocumentChargeSettlement settlement;
    public DocumentComputationCache(ParseArtifactStore store, DocumentBillingService billing) { this.store=store; this.billing=billing; }
    public record Saved(String billingId, String payer, String md5, String operation, String model, String created, JsonNode response) { }
    public JsonNode compute(String operation, String model, byte[] input, Supplier<JsonNode> work) {
        var context=DocumentWorkContext.current();
        if(context==null) return work.get();
        String hash=hash((operation+"\n"+model+"\n").getBytes(StandardCharsets.UTF_8),input);
        String root="computed/"+context.owner()+"/"+hash+"/";
        ParseArtifactStore.root(context.owner(),context.md5());
        try(var lock=store.lock(context.owner(),hash.substring(0,32))) {
            Saved saved=store.read(root+"value.json",Saved.class);
            if(saved==null) saved=store.read(root+"pending.json",Saved.class);
            if(saved==null) {
                billing.preflight(context.payer(),operation,"OCR".equals(operation)?1:0);
                JsonNode response=work.get();
                String upstream=response.path("id").asText(UUID.randomUUID().toString());
                saved=new Saved(hash((context.owner()+operation+upstream).getBytes(StandardCharsets.UTF_8)),
                        context.payer(),context.md5(),operation,model,Instant.now().toString(),response);
                // Save before billing; billing outages retry settlement without calling the paid provider again.
                store.json(root+"pending.json",saved);
            }
            store.put(root+"refs/"+context.md5(),new byte[0],"application/octet-stream");
            store.put(ParseArtifactStore.root(context.owner(),context.md5())+"computed/"+hash,new byte[0],"application/octet-stream");
            if(!"EMBEDDING".equals(operation)) billing.record(saved.billingId(),saved.payer(),saved.md5(),operation,
                    saved.model(),saved.response(),Instant.parse(saved.created()));
            if(!"EMBEDDING".equals(operation)) settlement.settle(saved.billingId());
            boolean complete="OCR".equals(operation)
                    ? saved.response().path("pages").isArray() && saved.response().path("pages").size()>0
                        && java.util.stream.StreamSupport.stream(saved.response().path("pages").spliterator(),false)
                            .allMatch(p->"stop".equals(p.path("finish_reason").asText()))
                    : "stop".equals(saved.response().path("choices").path(0).path("finish_reason").asText())
                        && !saved.response().path("choices").path(0).path("message").path("content").asText().isBlank();
            if(complete) store.json(root+"value.json",saved);
            store.remove(root+"pending.json");
            return saved.response();
        } catch(RuntimeException e) { throw e; }
        catch(Exception e) { throw new IllegalStateException("文档计算缓存或账单保存失败",e); }
    }
    public record Embeddings(List<float[]> vectors, int tokens, int reused) { }
    public Embeddings embeddings(String owner,String payer,String md5,String model,List<String> texts,
            java.util.function.Function<List<String>,com.yizhaoqi.smartpai.client.EmbeddingClient.EmbeddingUsageResult> call) {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var unique=new LinkedHashMap<String,String>();
        List<String> hashes=texts.stream().map(t->hash(("EMBEDDING\n"+model+"\n"+t).getBytes(StandardCharsets.UTF_8))).toList();
        for(int i=0;i<texts.size();i++) unique.putIfAbsent(hashes.get(i),texts.get(i));
        List<AutoCloseable> locks=new ArrayList<>();
        try {
            for(String h:new TreeSet<>(unique.keySet())) locks.add(store.lock(owner,h.substring(0,32)));
            Map<String,float[]> vectors=new HashMap<>();List<String> missing=new ArrayList<>();
            for(String h:unique.keySet()) {
                Saved saved=store.read("computed/"+owner+"/"+h+"/value.json",Saved.class);
                if(saved==null) missing.add(h);else vectors.put(h,mapper.treeToValue(saved.response(),float[].class));
            }
            int tokens=0;
            if(!missing.isEmpty()) {
                var result=call.apply(missing.stream().map(unique::get).toList());tokens=result.totalTokens();
                if(result.vectors().size()!=missing.size()) throw new IllegalStateException("Embedding 数量不一致");
                for(int i=0;i<missing.size();i++) {
                    String h=missing.get(i);float[] v=result.vectors().get(i);vectors.put(h,v);
                    store.json("computed/"+owner+"/"+h+"/value.json",new Saved("",payer,md5,"EMBEDDING",model,
                            Instant.now().toString(),mapper.valueToTree(v)));
                }
            }
            for(String h:unique.keySet()) {
                store.put("computed/"+owner+"/"+h+"/refs/"+md5,new byte[0],"application/octet-stream");
                store.put(ParseArtifactStore.root(owner,md5)+"computed/"+h,new byte[0],"application/octet-stream");
            }
            return new Embeddings(hashes.stream().map(vectors::get).toList(),tokens,texts.size()-missing.size());
        } catch(RuntimeException e) {throw e;}
        catch(Exception e) {throw new IllegalStateException("增量向量缓存失败",e);}
        finally {for(int i=locks.size()-1;i>=0;i--)try{locks.get(i).close();}catch(Exception e){throw new IllegalStateException("释放缓存锁失败",e);}}
    }
    public void release(String owner,String md5) throws Exception {
        for(String link:store.keys(ParseArtifactStore.root(owner,md5)+"computed/")) {
            String hash=link.substring(link.lastIndexOf('/')+1);String root="computed/"+owner+"/"+hash+"/";
            try(var lock=store.lock(owner,hash.substring(0,32))) {
                store.remove(root+"refs/"+md5);
                if(store.keys(root+"refs/").isEmpty()) for(String key:store.keys(root)) store.remove(key);
            }
        }
    }
    public static String hash(byte[]... parts) {
        try { var d=MessageDigest.getInstance("SHA-256");for(byte[] p:parts)d.update(p);return HexFormat.of().formatHex(d.digest()); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
}
