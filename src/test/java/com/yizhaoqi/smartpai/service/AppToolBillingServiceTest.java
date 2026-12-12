package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.*;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.DeepSeekAppsProperties;
import com.yizhaoqi.smartpai.model.*;
import com.yizhaoqi.smartpai.repository.AppToolCallRepository;
import com.yizhaoqi.smartpai.service.parse.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppToolBillingServiceTest {
    final AppToolCallRepository calls=mock(AppToolCallRepository.class);
    final DocumentBillingService billing=mock(DocumentBillingService.class);
    final DocumentChargeSettlement settlement=mock(DocumentChargeSettlement.class);
    final ParseArtifactStore store=mock(ParseArtifactStore.class);
    final DeepSeekAppsClient client=mock(DeepSeekAppsClient.class);
    final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    final Map<String,AppToolCall> saved=new LinkedHashMap<>();
    final Map<String,JsonNode> receipts=new HashMap<>();
    AppToolBillingService service;
    @BeforeEach void setup() throws Exception {
        when(calls.saveAndFlush(any())).thenAnswer(i->{AppToolCall c=i.getArgument(0);saved.put(c.getId(),c);return c;});
        when(calls.findById(anyString())).thenAnswer(i->Optional.ofNullable(saved.get(i.getArgument(0))));
        when(calls.findFirstByReuseKeyAndRetiredFalseOrderByCreatedAtDesc(anyString())).thenAnswer(i->saved.values().stream().filter(c->!c.isRetired()&&i.getArgument(0).equals(c.getReuseKey())).reduce((a,b)->b));
        when(calls.findTop100ByStateInOrderByCheckedAtAsc(any())).thenAnswer(i->saved.values().stream().filter(c->List.of("STARTED","UNKNOWN","SUCCEEDED").contains(c.getState())).toList());
        when(billing.quoteTool(anyString(),anyString(),anyString(),anyInt(),anyString(),any())).thenAnswer(i->{
            var row=new DocumentToolUsage();row.setId(i.getArgument(0));row.setUserId(i.getArgument(1));row.setOperation(i.getArgument(2));row.setPages(i.getArgument(3));return row;
        });
        when(store.lock(anyString(),anyString())).thenAnswer(i->(AutoCloseable)()->{});
        when(store.read(anyString(),eq(JsonNode.class))).thenAnswer(i->receipts.get(i.getArgument(0)));
        doAnswer(i->{receipts.put(i.getArgument(0),i.getArgument(1));return null;}).when(store).json(anyString(),any());
        doAnswer(i->{receipts.remove(i.getArgument(0));return null;}).when(store).remove(anyString());
        service=new AppToolBillingService(calls,billing,settlement,store,mapper,client,new DeepSeekAppsProperties());
    }
    @Test void successfulSearchAndFetchHaveSeparateEntries() throws Exception {
        var result=mapper.readTree("{\"results\":[{},{}]}");
        service.web("12","SEARCH",()->result);
        service.web("12","FETCH",()->mapper.createObjectNode().put("content","page"));
        verify(billing).quoteTool(anyString(),eq("12"),eq("SEARCH"),eq(1),anyString(),any());
        verify(billing,times(2)).recordTool(any());verify(settlement,times(2)).settle(anyString());
        service.web("12","SEARCH",()->mapper.createObjectNode().putArray("results").removeAll());
        service.web("12","FETCH",()->mapper.createObjectNode().put("content"," "));
        assertThrows(ResponseStatusException.class,()->service.web("12","SEARCH",()->{throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);}));
        verify(billing,times(2)).recordTool(any());
    }
    @Test void duplicateAttachmentReusesReceiptAndDeleteAllowsNewUpload() throws Exception {
        when(client.uploadFile(any(),anyString(),anyString())).thenReturn(mapper.readTree("{\"id\":\"file-one\"}"));
        var prepared=new AttachmentPagePreparer.Prepared(new byte[]{1},2,"pdf");
        var first=service.upload("12","conversation","a.pdf","rich_layout_recognition","hash",prepared);
        var second=service.upload("12","conversation","a.pdf","rich_layout_recognition","hash",prepared);
        assertEquals(first.callId(),second.callId());verify(client,times(1)).uploadFile(any(),anyString(),anyString());
        verify(billing,times(1)).recordTool(any());
        service.retire(first.callId(),"12");
        service.upload("12","conversation","a.pdf","rich_layout_recognition","hash",prepared);
        verify(client,times(2)).uploadFile(any(),anyString(),anyString());
    }
    @Test void settlementFailureReusesSuccessfulUploadAndCrossUserDoesNotReuse() throws Exception {
        when(client.uploadFile(any(),anyString(),anyString())).thenReturn(mapper.readTree("{\"id\":\"file-one\"}"));
        doThrow(new IllegalStateException("redis down")).doNothing().when(settlement).settle(anyString());
        var prepared=new AttachmentPagePreparer.Prepared(new byte[]{1},1,"pdf");
        assertThrows(IllegalStateException.class,()->service.upload("12","c","a.pdf","rich_layout_recognition","hash",prepared));
        service.upload("12","c","a.pdf","rich_layout_recognition","hash",prepared);
        verify(client,times(1)).uploadFile(any(),anyString(),anyString());
        service.upload("13","c","a.pdf","rich_layout_recognition","hash",prepared);
        verify(client,times(2)).uploadFile(any(),anyString(),anyString());
    }
    @Test void timedOutUploadIsRecoveredByUniqueRemoteNameWithoutResubmitting() throws Exception {
        when(client.uploadFile(any(),anyString(),anyString())).thenThrow(new IllegalStateException("connection lost"));
        var prepared=new AttachmentPagePreparer.Prepared(new byte[]{1},3,"pdf");
        assertThrows(IllegalStateException.class,()->service.upload("12","c","a.pdf","rich_layout_recognition","hash",prepared));
        AppToolCall call=saved.values().iterator().next();assertEquals("UNKNOWN",call.getState());
        call.setCreatedAt(Instant.now().minusSeconds(1000));
        var remote=mapper.createObjectNode().put("id","file-recovered").put("filename",call.getRemoteName()).put("purpose",call.getPurpose());
        var list=mapper.createObjectNode();list.putArray("data").add(remote);
        when(client.listFiles(anyString(),isNull())).thenReturn(list);
        service.recover();assertEquals("BILLED",call.getState());
        var recovered=service.upload("12","c","a.pdf","rich_layout_recognition","hash",prepared);
        assertEquals("file-recovered",recovered.remote().path("id").asText());
        verify(client,times(1)).uploadFile(any(),anyString(),anyString());verify(settlement,times(1)).settle(anyString());
    }
}
