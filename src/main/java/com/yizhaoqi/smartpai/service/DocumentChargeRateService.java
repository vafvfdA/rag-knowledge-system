package com.yizhaoqi.smartpai.service;
import com.yizhaoqi.smartpai.config.DocumentBillingProperties;
import com.yizhaoqi.smartpai.repository.*;
import com.yizhaoqi.smartpai.model.RechargeOrder;
import org.springframework.stereotype.Service;
import java.math.*;

@Service
public class DocumentChargeRateService {
    private final RechargePackageRepository packages;
    private final RechargeOrderRepository orders;
    private final DocumentBillingProperties config;
    public DocumentChargeRateService(RechargePackageRepository packages,RechargeOrderRepository orders,DocumentBillingProperties config) {
        this.packages=packages;this.orders=orders;this.config=config;
    }
    public BigDecimal rate(String user) {
        BigDecimal rate=BigDecimal.ZERO;
        for(var p:packages.findAllByEnabledTrueAndDeletedFalseOrderBySortOrderAsc())
            rate=rate.max(rateFor(p.getPackagePrice(),p.getLlmToken(),p.getEmbeddingToken()));
        for(var p:orders.findByUserIdAndStatusOrderByCreatedAtDesc(user,RechargeOrder.OrderStatus.SUCCEED))
            rate=rate.max(rateFor(p.getAmount(),p.getLlmToken(),p.getEmbeddingToken()));
        if(config.getLlmTokensPerCny()!=null)rate=rate.max(config.getLlmTokensPerCny());
        if(rate.signum()<=0)throw new IllegalStateException("请配置有效充值套餐或文档计费折算比例");
        return rate.divide(new BigDecimal("1000"),0,RoundingMode.CEILING).multiply(new BigDecimal("1000"));
    }
    BigDecimal rateFor(Long cents,Long llm,Long embedding) {
        if(cents==null||cents<=0||llm==null||llm<=0)return BigDecimal.ZERO;
        BigDecimal available=BigDecimal.valueOf(cents,2).multiply(config.getUsableRevenueFraction())
                .subtract(BigDecimal.valueOf(embedding==null?0:embedding).multiply(config.getEmbeddingCnyPerMillion()).movePointLeft(6));
        if(available.signum()<=0)throw new IllegalStateException("充值套餐收入不足以覆盖预留的向量成本，请先调整套餐");
        return BigDecimal.valueOf(llm).divide(available,4,RoundingMode.CEILING);
    }
}
