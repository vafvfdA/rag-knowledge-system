package com.yizhaoqi.smartpai.controller;
import com.yizhaoqi.smartpai.repository.DocumentToolUsageRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.data.domain.PageRequest;
import java.util.Map;
@RestController @RequestMapping("/api/v1/users/document-charges")
public class DocumentChargeController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.yizhaoqi.smartpai.service.AppToolBillingService toolBilling;
    private final DocumentToolUsageRepository records;
    public DocumentChargeController(DocumentToolUsageRepository records) {this.records=records;}
    @GetMapping("/pending") public Map<String,Object> pending(@RequestAttribute("userId") String user) {
        return Map.of("code",200,"data",toolBilling.pending(user));
    }
    @GetMapping public Map<String,Object> list(@RequestAttribute("userId") String user,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="10") int size) {
        return Map.of("code",200,"data",records.findByUserIdOrderByCreatedAtDesc(user,PageRequest.of(Math.max(0,page-1),Math.max(1,Math.min(100,size)))).map(this::view));
    }
    private Map<String,Object> view(com.yizhaoqi.smartpai.model.DocumentToolUsage row) {
        Map<String,Object> item=new java.util.LinkedHashMap<>();
        item.put("id",row.getId());item.put("operation",row.getOperation());item.put("pages",row.getPages());
        item.put("requests",row.getRequests());item.put("inputTokens",row.getInputTokens());item.put("outputTokens",row.getOutputTokens());
        item.put("cachedInputTokens",row.getCachedInputTokens());item.put("amountCny",row.getAmountCny());
        item.put("chargedLlmTokens",row.getChargedLlmTokens());item.put("tokensPerCny",row.getTokensPerCny());
        item.put("referenceLabel",row.getReferenceLabel());item.put("fileMd5",row.getFileMd5());
        item.put("settled",row.isSettled());item.put("createdAt",row.getCreatedAt());
        item.put("priceVersion",row.getPriceVersion());item.put("rateSnapshot",row.getRateSnapshot());
        return item;
    }
}
