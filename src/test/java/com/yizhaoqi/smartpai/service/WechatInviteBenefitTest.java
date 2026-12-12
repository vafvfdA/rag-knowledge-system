package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.config.*;
import com.yizhaoqi.smartpai.exception.*;
import com.yizhaoqi.smartpai.model.*;
import com.yizhaoqi.smartpai.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WechatInviteBenefitTest {
    @Test void claimSnapshotsBenefitAndOnlyConsumesOnce() {
        var users=mock(UserRepository.class); var codes=mock(InviteCodeRepository.class);
        var service=new InviteCodeService(codes,users);
        var properties=new AppAuthProperties();
        ReflectionTestUtils.setField(service,"authProperties",properties);
        User user=new User();user.setId(1L);user.setUsername("test");user.setWechatOpenId("test-openid");
        when(users.findByUsername("test")).thenReturn(Optional.of(user));
        when(users.lockForAccounting(1L)).thenReturn(Optional.of(user));
        InviteCode code=new InviteCode();code.setId(9L);code.setEnabled(true);code.setMaxUses(1);code.setUsedCount(0);
        when(codes.findByCodeForUpdate("TEST")).thenReturn(Optional.of(code));
        when(codes.findByCode("TEST")).thenReturn(Optional.of(code));
        assertEquals(10000L,service.redeem("test","test").get("llmTokens"));
        assertEquals(1,code.getUsedCount());assertEquals(9L,user.getRedeemedInviteCodeId());
        assertNotNull(user.getInviteClaimedAt());
        properties.getInviteBenefit().setLlmTokens(99999);
        assertEquals(10000L,user.getInviteLlmTokens());
        assertThrows(CustomException.class,()->service.redeem("test","test"));
        assertEquals(1,code.getUsedCount());
    }

    @Test void expiredCodeDoesNotGrantOrConsume() {
        var users=mock(UserRepository.class);var codes=mock(InviteCodeRepository.class);
        var service=new InviteCodeService(codes,users);
        ReflectionTestUtils.setField(service,"authProperties",new AppAuthProperties());
        User user=new User();user.setId(1L);user.setWechatOpenId("test");
        when(users.findByUsername("test")).thenReturn(Optional.of(user));when(users.lockForAccounting(1L)).thenReturn(Optional.of(user));
        InviteCode code=new InviteCode();code.setEnabled(true);code.setMaxUses(1);code.setUsedCount(0);code.setExpiresAt(LocalDateTime.now().minusDays(1));
        when(codes.findByCodeForUpdate("TEST")).thenReturn(Optional.of(code));
        assertThrows(CustomException.class,()->service.redeem("test","test"));
        assertNull(user.getInviteClaimedAt());assertEquals(0,code.getUsedCount());verify(users,never()).save(any());
    }

    @Test void newWechatAccountGetsNoRegistrationGiftAndExistingPaymentLedgerRestoresBalance() {
        var users=mock(UserRepository.class);var records=mock(UserTokenRecordRepository.class);var redis=mock(StringRedisTemplate.class);
        var properties=new UsageQuotaProperties();properties.getLlm().setInitTokens(999999);
        User user=new User();user.setId(1L);user.setWechatOpenId("test");
        when(users.findById(1L)).thenReturn(Optional.of(user));
        var tokens=new UserTokenService(redis,properties,records,mock(UserDailyChatCountRepository.class),users);
        var values=mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString())).thenReturn(true);
        assertEquals(0L,tokens.getLlmTokenBalance("1"));
        var quota=new UsageBalanceQuotaService(redis,properties,tokens);
        assertThrows(InsufficientBalanceException.class,()->quota.reserveLlmTokens("1",1,1));
        user.setInviteLlmTokens(10000L);
        when(records.sumAmountByUserIdAndTokenTypeAndChangeType("1",UserTokenRecord.TokenType.LLM,UserTokenRecord.ChangeType.INCREASE)).thenReturn(20000L);
        when(records.sumAmountByUserIdAndTokenTypeAndChangeType("1",UserTokenRecord.TokenType.LLM,UserTokenRecord.ChangeType.CONSUME)).thenReturn(3000L);

        assertEquals(27000L,tokens.getLlmTokenBalance("1"));
        assertEquals(30000L,tokens.getUserLlmTotalIncreaseTokens("1"));
        assertDoesNotThrow(()->quota.reserveLlmTokens("1",1,1));
    }
}
