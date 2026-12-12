package com.yizhaoqi.smartpai.service.parse;
import com.fasterxml.jackson.databind.*;
import com.yizhaoqi.smartpai.service.*;
import com.yizhaoqi.smartpai.client.EmbeddingClient;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentComputationCacheTest {
    private final Map<String,byte[]> data=new HashMap<>(); private final ObjectMapper mapper=new ObjectMapper();
    private final ParseArtifactStore store=mock(ParseArtifactStore.class);
    private final DocumentChargeSettlement settlement=mock(DocumentChargeSettlement.class);
    private DocumentComputationCache cache;
    private static final String A="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", B="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    @BeforeEach void setup() throws Exception {
        when(store.lock(anyString(),anyString())).thenAnswer(i->(AutoCloseable)()->{});
        when(store.read(anyString(),eq(DocumentComputationCache.Saved.class))).thenAnswer(i->data.containsKey(i.getArgument(0))?mapper.readValue(data.get(i.getArgument(0)),DocumentComputationCache.Saved.class):null);
        doAnswer(i->{data.put(i.getArgument(0),mapper.writeValueAsBytes(i.getArgument(1)));return null;}).when(store).json(anyString(),any());
        doAnswer(i->{data.put(i.getArgument(0),i.getArgument(1));return null;}).when(store).put(anyString(),any(),anyString());
        doAnswer(i->{data.remove(i.getArgument(0));return null;}).when(store).remove(anyString());
        when(store.keys(anyString())).thenAnswer(i->data.keySet().stream().filter(k->k.startsWith(i.getArgument(0))).toList());
        cache=new DocumentComputationCache(store,mock(DocumentBillingService.class));ReflectionTestUtils.setField(cache,"settlement",settlement);
    }
    @Test void changedVersionReusesOnlyIdenticalOwnedPagesAndReleasesReferences() throws Exception {
        AtomicInteger calls=new AtomicInteger();var response=mapper.readTree("{\"id\":\"ocr-1\",\"pages\":[{\"finish_reason\":\"stop\"}]}");
        try(var c=DocumentWorkContext.open("12","12",A)) {cache.compute("OCR","v1",new byte[]{1},()->{calls.incrementAndGet();return response;});}
        try(var c=DocumentWorkContext.open("12","12",B)) {
            cache.compute("OCR","v1",new byte[]{1},()->fail("unchanged page must not call provider"));
            cache.compute("OCR","v1",new byte[]{2},()->{calls.incrementAndGet();return response;});
        }
        assertEquals(2,calls.get());cache.release("12",A);
        assertTrue(data.keySet().stream().anyMatch(k->k.startsWith("computed/12/")&&k.endsWith("value.json")));
        cache.release("12",B);assertTrue(data.keySet().stream().noneMatch(k->k.startsWith("computed/12/")));
        try(var c=DocumentWorkContext.open("13","13",A)) {cache.compute("OCR","v1",new byte[]{1},()->{calls.incrementAndGet();return response;});}
        assertEquals(3,calls.get());
    }
    @Test void embeddingsBatchOnlyChangedChunksAndInvalidateOnModelChange() {
        AtomicInteger embedded=new AtomicInteger();
        java.util.function.Function<List<String>,EmbeddingClient.EmbeddingUsageResult> api=texts->{embedded.addAndGet(texts.size());return new EmbeddingClient.EmbeddingUsageResult(texts.stream().map(t->new float[]{t.length(),1}).toList(),texts.size()*10,"v1");};
        var first=cache.embeddings("12","12",A,"v1",List.of("same","old"),api);assertEquals(20,first.tokens());
        var next=cache.embeddings("12","12",B,"v1",List.of("same","new","same"),api);
        assertEquals(10,next.tokens());assertEquals(2,next.reused());assertEquals(3,embedded.get());
        cache.embeddings("12","12",B,"v2",List.of("same","new"),api);assertEquals(5,embedded.get());
    }
    @Test void settlementFailureRetriesReceiptWithoutPayingProviderAgain() throws Exception {
        doThrow(new IllegalStateException("redis unavailable")).doNothing().when(settlement).settle(anyString());
        AtomicInteger calls=new AtomicInteger();var response=mapper.readTree("{\"id\":\"ocr-2\",\"pages\":[{\"finish_reason\":\"stop\"}]}");
        try(var c=DocumentWorkContext.open("12","12",A)) {
            assertThrows(IllegalStateException.class,()->cache.compute("OCR","v1",new byte[]{1},()->{calls.incrementAndGet();return response;}));
            cache.compute("OCR","v1",new byte[]{1},()->fail("must reuse pending receipt"));
        }
        assertEquals(1,calls.get());
    }
}
