package com.yizhaoqi.smartpai.service;
import com.yizhaoqi.smartpai.config.DocumentBillingProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.*;
import org.springframework.core.io.FileSystemResource;
import java.math.BigDecimal;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class DocumentBillingConfigurationTest {
    @Test void documentedEnvironmentPricesAndEmptyOptionalRateActuallyBind() throws Exception {
        var env=new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("test-prices",Map.of(
                "DOCUMENT_BILLING_SEARCH_PER_THOUSAND_REQUESTS","7",
                "DOCUMENT_BILLING_ATTACHMENT_PER_THOUSAND_PAGES","2.3",
                "DOCUMENT_BILLING_LLM_TOKENS_PER_CNY","")));
        // 测试 classpath 自带精简 application.yml；这里验证生产实际使用的映射。
        for(var source:new YamlPropertySourceLoader().load("app",new FileSystemResource("src/main/resources/application.yml")))env.getPropertySources().addLast(source);
        var properties=Binder.get(env).bind("document.billing",Bindable.of(DocumentBillingProperties.class)).orElseThrow(IllegalStateException::new);
        assertEquals(new BigDecimal("7"),properties.getSearchPerThousandRequests());
        assertEquals(new BigDecimal("2.3"),properties.getAttachmentPerThousandPages());
        assertNull(properties.getLlmTokensPerCny());assertTrue(properties.getHolidays().isEmpty());
    }
}
