package com.yizhaoqi.smartpai.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.DeleteByQueryRequest;
import com.yizhaoqi.smartpai.service.index.KnowledgeIndexNames;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ElasticsearchServiceTest {

    @Test
    void deleteMatchesBothFileAndUploader() throws Exception {
        ElasticsearchClient esClient = mock(ElasticsearchClient.class);
        ElasticsearchService service = new ElasticsearchService();
        ReflectionTestUtils.setField(service, "esClient", esClient);

        service.deleteByFileMd5AndUserId("md5", "u1");

        ArgumentCaptor<DeleteByQueryRequest> request = ArgumentCaptor.forClass(DeleteByQueryRequest.class);
        verify(esClient).deleteByQuery(request.capture());
        // 默认清理所有版本索引，避免回滚后已删除的文档"复活"
        assertEquals(List.of(KnowledgeIndexNames.ALL_INDICES_PATTERN), request.getValue().index());
        List<Query> filters = request.getValue().query().bool().filter();
        assertEquals("fileMd5", filters.get(0).term().field());
        assertEquals("md5", filters.get(0).term().value().stringValue());
        assertEquals("userId", filters.get(1).term().field());
        assertEquals("u1", filters.get(1).term().value().stringValue());
    }
}
