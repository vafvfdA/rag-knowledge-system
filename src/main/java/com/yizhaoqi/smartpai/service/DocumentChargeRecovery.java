package com.yizhaoqi.smartpai.service;
import com.yizhaoqi.smartpai.repository.DocumentToolUsageRepository;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
@Component
public class DocumentChargeRecovery {
    private final DocumentToolUsageRepository records; private final DocumentChargeSettlement settlement;
    public DocumentChargeRecovery(DocumentToolUsageRepository records,DocumentChargeSettlement settlement) {this.records=records;this.settlement=settlement;}
    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void recover() {
        for(var row:records.findTop100BySettledFalseOrderByCreatedAtAsc()) {
            try {settlement.settle(row.getId());}
            catch(Exception e) {org.slf4j.LoggerFactory.getLogger(getClass()).warn("文档账单等待重试: {}",row.getId());}
        }
    }
}
