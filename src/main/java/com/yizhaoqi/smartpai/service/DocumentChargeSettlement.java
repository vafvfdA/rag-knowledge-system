package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.repository.DocumentToolUsageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.List;

@Service
public class DocumentChargeSettlement {
    private final DocumentToolUsageRepository records;
    private final StringRedisTemplate redis;
    private final UserTokenService tokens;
    public DocumentChargeSettlement(DocumentToolUsageRepository records,StringRedisTemplate redis,UserTokenService tokens) {
        this.records=records;this.redis=redis;this.tokens=tokens;
    }
    /** DB outbox + permanent Redis receipt: retry after a crash cannot debit the same row twice. */
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void settle(String id) {
        var row=records.lockById(id).orElseThrow();if(row.isSettled())return;
        tokens.getLlmTokenBalance(row.getUserId());
        var receipt=redis.execute(new DefaultRedisScript<>("""
                local saved=redis.call('GET',KEYS[2])
                if saved then return saved end
                local grant=tonumber(ARGV[2])
                local before=tonumber(redis.call('GET',KEYS[1]) or '0')+grant
                local after=redis.call('DECRBY',KEYS[1],ARGV[1])+grant
                local receipt=tostring(before)..':'..tostring(after)
                redis.call('SET',KEYS[2],receipt)
                redis.call('INCR',KEYS[3])
                return receipt
                """,String.class),List.of("user:token:llm:"+row.getUserId(),"document:charge:"+id,"quota:llm:requests:user:"+row.getUserId()),String.valueOf(row.getChargedLlmTokens()),String.valueOf(tokens.getInviteGrant(row.getUserId(),com.yizhaoqi.smartpai.model.UserTokenRecord.TokenType.LLM)));
        if(receipt==null)throw new IllegalStateException("文档费用扣减未确认");
        String[] values=receipt.split(":");row.setBalanceBefore(Long.valueOf(values[0]));row.setBalanceAfter(Long.valueOf(values[1]));
        tokens.recordDocumentConsumption(row.getUserId(),row.getChargedLlmTokens(),row.getBalanceBefore(),row.getBalanceAfter());
        row.setSettled(true);records.saveAndFlush(row);
    }
}
