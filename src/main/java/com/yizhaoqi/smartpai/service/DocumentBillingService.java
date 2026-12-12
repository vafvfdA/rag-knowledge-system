package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yizhaoqi.smartpai.config.DocumentBillingProperties;
import com.yizhaoqi.smartpai.model.DocumentToolUsage;
import com.yizhaoqi.smartpai.repository.DocumentToolUsageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.*;
import java.time.*;

@Service
public class DocumentBillingService {
    private final DocumentToolUsageRepository records;
    private final DocumentBillingProperties prices;
    private final DocumentChargeRateService rates;
    private final UserTokenService tokens;
    public DocumentBillingService(DocumentToolUsageRepository records, DocumentBillingProperties prices,DocumentChargeRateService rates,UserTokenService tokens) {
        this.records=records; this.prices=prices;this.rates=rates;this.tokens=tokens;
    }
    public void preflight(String payer,String operation,int pages) {
        if(!prices.isDebitLlmBalance())return;
        BigDecimal budget="OCR".equals(operation)?prices.getOcrPerThousandPages().multiply(BigDecimal.valueOf(pages)).movePointLeft(3)
                :prices.getVisionInputPerMillion().multiply(new BigDecimal("8192")).add(prices.getVisionOutputPerMillion().multiply(new BigDecimal("2200"))).movePointLeft(6);
        long required=budget.multiply(rates.rate(payer)).setScale(0,RoundingMode.CEILING).longValueExact();
        if(tokens.getLlmTokenBalance(payer)<required)throw new com.yizhaoqi.smartpai.exception.InsufficientBalanceException("文档解析 LLM 余额不足，预估需要 "+required);
    }
    /** 固定单位工具在调用前冻结价格和折算比例，确认成功后才入账。 */
    public DocumentToolUsage quoteTool(String id,String payer,String operation,int units,String label,Instant created) {
        if(units<0)throw new IllegalArgumentException("无效工具用量");
        BigDecimal price=switch(operation) {
            case "SEARCH" -> prices.getSearchPerThousandRequests();
            case "FETCH" -> prices.getFetchPerThousandRequests();
            case "ATTACHMENT_PARSE" -> prices.getAttachmentPerThousandPages();
            default -> throw new IllegalArgumentException("不支持的工具计费类型");
        };
        if(price.signum()<0)throw new IllegalStateException("工具价格不可为负数");
        var row=new DocumentToolUsage();row.setId(id);row.setUserId(payer);row.setOperation(operation);
        row.setCreatedAt(created);row.setPriceVersion(prices.getPriceVersion());row.setModel("deepseek-tools");
        row.setReferenceLabel(label==null?null:label.substring(0,Math.min(label.length(),200)));
        boolean pages="ATTACHMENT_PARSE".equals(operation);
        if(pages)row.setPages(units);else row.setRequests(units);
        row.setRateSnapshot("CNY/1000 "+(pages?"submitted PDF pages":"successful requests")+"="+price);
        BigDecimal amount=price.multiply(BigDecimal.valueOf(units)).movePointLeft(3);
        row.setAmountCny(amount.setScale(9,RoundingMode.HALF_UP));
        if(prices.isDebitLlmBalance()&&amount.signum()>0) {
            row.setTokensPerCny(rates.rate(payer));
            row.setChargedLlmTokens(amount.multiply(row.getTokensPerCny()).setScale(0,RoundingMode.CEILING).longValueExact());
            if(tokens.getLlmTokenBalance(payer)<row.getChargedLlmTokens())
                throw new com.yizhaoqi.smartpai.exception.InsufficientBalanceException("LLM 余额不足，工具调用需要 "+row.getChargedLlmTokens());
        }
        row.setSettled(row.getChargedLlmTokens()==0);return row;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void recordTool(DocumentToolUsage row) {
        if(!records.existsById(row.getId()))records.saveAndFlush(row);
    }
    /** Upstream response is already durable; retries reuse this immutable rate snapshot. */
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void record(String id, String payer, String md5, String operation, String model, JsonNode response, Instant created) {
        if (records.existsById(id)) return;
        var row = new DocumentToolUsage(); row.setId(id); row.setUserId(payer); row.setFileMd5(md5);
        row.setOperation(operation); row.setModel(model); row.setUpstreamId(response.path("id").asText(""));
        row.setCreatedAt(created); row.setPriceVersion(prices.getPriceVersion());
        JsonNode usage=response.path("usage");
        row.setInputTokens(usage.path("prompt_tokens").asLong(usage.path("input_tokens").asLong()));
        row.setOutputTokens(usage.path("completion_tokens").asLong(usage.path("output_tokens").asLong()));
        row.setCachedInputTokens(Math.min(row.getInputTokens(),usage.path("prompt_cache_hit_tokens").asLong()));
        BigDecimal amount;
        if ("OCR".equals(operation)) {
            int pages=response.path("page_count").asInt(response.path("pages").size());
            if(pages<1) throw new IllegalStateException("OCR 缺少计费用量");
            row.setPages(pages); amount=prices.getOcrPerThousandPages().multiply(BigDecimal.valueOf(pages)).movePointLeft(3);
            row.setRateSnapshot("CNY/1000 pages="+prices.getOcrPerThousandPages());
        } else {
            if (row.getInputTokens()+row.getOutputTokens()<=0) throw new IllegalStateException("视觉接口缺少计费用量");
            BigDecimal factor=offPeak(created)?new BigDecimal("0.5"):BigDecimal.ONE;
            amount=prices.getVisionInputPerMillion().multiply(BigDecimal.valueOf(row.getInputTokens()-row.getCachedInputTokens()))
                    .add(prices.getVisionCachedInputPerMillion().multiply(BigDecimal.valueOf(row.getCachedInputTokens())))
                    .add(prices.getVisionOutputPerMillion().multiply(BigDecimal.valueOf(row.getOutputTokens())))
                    .multiply(factor).movePointLeft(6);
            row.setRateSnapshot("CNY/1M input="+prices.getVisionInputPerMillion()+",cached="+prices.getVisionCachedInputPerMillion()
                    +",output="+prices.getVisionOutputPerMillion()+",timeFactor="+factor);
        }
        row.setAmountCny(amount.setScale(9,RoundingMode.HALF_UP));
        if(prices.isDebitLlmBalance()) {
            row.setTokensPerCny(rates.rate(payer));
            row.setChargedLlmTokens(amount.multiply(row.getTokensPerCny()).setScale(0,RoundingMode.CEILING).longValueExact());
        }
        row.setSettled(!prices.isDebitLlmBalance());
        records.saveAndFlush(row);
    }
    boolean offPeak(Instant time) {
        var t=time.atZone(ZoneId.of("Asia/Shanghai"));
        return t.getDayOfWeek().getValue()>=6 || prices.getHolidays().contains(t.toLocalDate().toString())
                || !(t.getHour()>=9&&t.getHour()<12 || t.getHour()>=14&&t.getHour()<18);
    }
}
