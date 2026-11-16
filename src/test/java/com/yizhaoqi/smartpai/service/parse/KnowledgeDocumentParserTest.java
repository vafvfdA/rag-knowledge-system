package com.yizhaoqi.smartpai.service.parse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.KnowledgeParsingProperties;
import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KnowledgeDocumentParserTest {
    private static final String MD5 = "0123456789abcdef0123456789abcdef";
    private final Map<String, byte[]> objects = new HashMap<>();
    private final ObjectMapper mapper = new ObjectMapper();
    private final DeepSeekAppsClient client = mock(DeepSeekAppsClient.class);
    private final KnowledgeParsingProperties properties = new KnowledgeParsingProperties();
    private KnowledgeDocumentParser parser;
    @BeforeEach void setup() throws Exception {
        ParseArtifactStore store = mock(ParseArtifactStore.class);
        when(store.lock(anyString(), anyString())).thenAnswer(i -> (AutoCloseable) () -> { });
        when(store.read(anyString(), eq(ParsedDocument.class))).thenAnswer(i -> objects.containsKey(i.getArgument(0))
                ? mapper.readValue(objects.get(i.getArgument(0)), ParsedDocument.class) : null);
        doAnswer(i -> { objects.put(i.getArgument(0), mapper.writeValueAsBytes(i.getArgument(1))); return null; })
                .when(store).json(anyString(), any());
        when(client.modelName()).thenReturn("deepseek-flash");
        var files = mock(FileUploadRepository.class); var file = new FileUpload(); file.setFileName("test.pdf");
        when(files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(anyString(), anyString())).thenReturn(Optional.of(file));
        parser = new KnowledgeDocumentParser(store, client, properties, files);
    }
    @Test void reusesParsedPagesButSeparatesOwnerContentAndVersion() throws Exception {
        byte[] pdf = pdf(false); AtomicInteger calls = new AtomicInteger();
        KnowledgeDocumentParser.PdfTextExtractor extract = in -> { calls.incrementAndGet(); return List.of(new ParsedDocument.PageText(1,"native text")); };
        parser.parse("1", MD5, new ByteArrayInputStream(pdf), extract);
        parser.parse("1", MD5, new ByteArrayInputStream(pdf), extract);
        assertEquals(1, calls.get());
        parser.parse("2", MD5, new ByteArrayInputStream(pdf), extract);
        assertEquals(2, calls.get());
        properties.setVersion("visual-v2");
        parser.parse("1", MD5, new ByteArrayInputStream(pdf), extract);
        assertEquals(3, calls.get());
        parser.parse("1", MD5, new ByteArrayInputStream(pdf(false)), extract);
        // PDFBox adds a distinct document ID; cache validates the actual bytes, not only client-supplied MD5.
        assertEquals(4, calls.get());
        verify(client, never()).describeImage(any());
        verify(client, never()).provider(); // 原生文本缓存不要求视觉服务凭据。
    }
    @Test void retryAfterVisualFailureReusesOcrAndDoesNotPublishIncompleteManifest() throws Exception {
        byte[] pdf = pdf(true); AtomicInteger calls = new AtomicInteger();
        KnowledgeDocumentParser.PdfTextExtractor extract = in -> { calls.incrementAndGet(); return List.of(new ParsedDocument.PageText(1,"native text")); };
        when(client.describeImage(any())).thenThrow(new IllegalStateException("temporary failure")).thenReturn("red rectangle");
        assertThrows(IOException.class, () -> parser.parse("1", MD5, new ByteArrayInputStream(pdf), extract));
        assertTrue(objects.keySet().stream().noneMatch(k -> k.endsWith("complete.json")));
        var result = parser.parse("1", MD5, new ByteArrayInputStream(pdf), extract);
        assertEquals(1, calls.get());
        assertTrue(result.blocks().stream().anyMatch(b -> b.kind().equals("VISUAL_DESCRIPTION") && b.objectKey().endsWith(".png")));
    }
    @Test void rejectsPageBudgetBeforePaidWork() throws Exception {
        properties.setMaxPages(0);
        assertThrows(IOException.class, () -> parser.parse("1", MD5, new ByteArrayInputStream(pdf(true)), in -> fail("must not parse")));
        verify(client, never()).describeImage(any());
    }
    @Test void repeatsTableHeadersWithoutSplittingRows() {
        List<List<String>> rows = new ArrayList<>(); rows.add(List.of("季度", "营收（万元）"));
        for (int i=0;i<500;i++) rows.add(List.of("Q"+i, "1200"));
        List<ParsedDocument.Block> blocks = new ArrayList<>(); KnowledgeDocumentParser.table("财报", rows, blocks);
        assertTrue(blocks.size() > 1);
        assertTrue(blocks.stream().allMatch(b -> b.kind().equals("TABLE") && b.text().contains("| 季度 | 营收（万元） |")));
        assertEquals(1, blocks.stream().filter(b -> b.text().contains("| Q499 | 1200 |")).count());
    }
    @Test void csvPreservesQuotedCommasNewlinesAndRejectsIncompleteInput() throws Exception {
        assertEquals(List.of(List.of("Name", "Note"), List.of("a,b", "line 1\nline \"2\"")),
                KnowledgeDocumentParser.csv("Name,Note\r\n\"a,b\",\"line 1\nline \"\"2\"\"\"\r\n"));
        assertThrows(IOException.class, () -> KnowledgeDocumentParser.csv("a,\"unfinished"));
        assertThrows(IOException.class, () -> KnowledgeDocumentParser.csv("x,".repeat(256) + "x"));
    }
    private byte[] pdf(boolean image) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(); doc.addPage(page);
            try (PDPageContentStream canvas = new PDPageContentStream(doc,page)) {
                canvas.beginText();canvas.setFont(PDType1Font.HELVETICA,12);canvas.newLineAtOffset(30,700);canvas.showText("test "+UUID.randomUUID());canvas.endText();
                if(image){canvas.setNonStrokingColor(java.awt.Color.RED);canvas.addRect(30,400,200,100);canvas.fill();}
            }
            doc.save(out);return out.toByteArray();
        }
    }
}
