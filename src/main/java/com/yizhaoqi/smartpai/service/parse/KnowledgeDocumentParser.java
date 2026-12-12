package com.yizhaoqi.smartpai.service.parse;

import com.yizhaoqi.smartpai.client.DeepSeekAppsClient;
import com.yizhaoqi.smartpai.config.KnowledgeParsingProperties;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import com.yizhaoqi.smartpai.utils.RequestDeadline;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

@Service
public class KnowledgeDocumentParser {
    private final ParseArtifactStore store;
    private final DeepSeekAppsClient client;
    private final KnowledgeParsingProperties properties;
    private final FileUploadRepository files;
    public KnowledgeDocumentParser(ParseArtifactStore store, DeepSeekAppsClient client,
            KnowledgeParsingProperties properties, FileUploadRepository files) {
        this.store = store; this.client = client; this.properties = properties; this.files = files;
    }
    public boolean enabled() { return properties.isEnabled(); }
    public boolean hasUpload(String owner,String md5) {return files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5,owner).isPresent();}
    @FunctionalInterface public interface PdfTextExtractor { List<ParsedDocument.PageText> extract(InputStream input) throws IOException; }

    public ParsedDocument parse(String owner, String md5, InputStream input, PdfTextExtractor pdfText) throws IOException {
        return parse(owner, md5, input, pdfText, true);
    }
    public ParsedDocument estimate(String owner, String md5, InputStream input, PdfTextExtractor pdfText) throws IOException {
        return parse(owner, md5, input, pdfText, false);
    }
    private ParsedDocument parse(String owner, String md5, InputStream input, PdfTextExtractor pdfText, boolean includeVisual) throws IOException {
        String root = ParseArtifactStore.root(owner, md5);
        String name = files.findFirstByFileMd5AndUserIdOrderByCreatedAtDesc(md5, owner)
                .map(f -> f.getFileName()).orElse("document.bin");
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "bin";
        if (!ext.matches("[a-z0-9]{1,12}")) ext = "bin";
        Path dir = Files.createTempDirectory("paismart-parse-");
        var inherited=DocumentWorkContext.current();
        try (var work=DocumentWorkContext.open(owner,inherited!=null?inherited.payer():owner,md5);
             var ignored = store.lock(owner, md5);
             var deadline = RequestDeadline.open(System.nanoTime() + TimeUnit.MINUTES.toNanos(8))) {
            Path file = dir.resolve("source." + ext);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long count = 0;
            try (var out = Files.newOutputStream(file)) {
                byte[] buffer = new byte[65536]; int n;
                while ((n = input.read(buffer)) != -1) {
                    count += n;
                    if (count > properties.getMaxFileMb() * 1024L * 1024L) throw new IOException("文档超过解析大小上限");
                    digest.update(buffer, 0, n); out.write(buffer, 0, n);
                }
            }
            if (count == 0) throw new IOException("文件为空");
            String sha = HexFormat.of().formatHex(digest.digest());
            String version = properties.getVersion() + "-" + client.modelName();
            if (!version.matches("[A-Za-z0-9_.-]+")) throw new IOException("无效解析版本");
            String prefix = root + version + "/" + sha + "/";
            ParsedDocument cached = store.read(prefix + "complete.json", ParsedDocument.class);
            if (cached != null) return cached;
            String mime = new Tika().detect(file);
            List<ParsedDocument.Block> blocks = new ArrayList<>();
            if (mime.equals("application/pdf")) {
                pdf(file, prefix, pdfText, blocks, includeVisual);
            } else if (mime.startsWith("image/")) {
                raster(file, prefix, blocks, includeVisual);
            } else if (ext.equals("csv")) {
                table("CSV 表格", csv(Files.readString(file)), blocks);
            } else if (Set.of("xls", "xlsx").contains(ext)) {
                spreadsheet(file, blocks);
                // 表格中的图表与图片也要保留；只含单元格数据时无需渲染或调用模型。
                if (ext.equals("xls") || hasEmbeddedVisuals(file)) pdf(convertOffice(file, dir, prefix), prefix, pdfText, blocks, includeVisual);
            } else if (Set.of("doc", "docx", "ppt", "pptx", "odt", "odp").contains(ext)) {
                if (ext.equals("docx")) wordTables(file, blocks);
                pdf(convertOffice(file, dir, prefix), prefix, pdfText, blocks, includeVisual);
            } else {
                Tika tika = new Tika(); tika.setMaxStringLength(properties.getMaxTextChars() + 1);
                String text = tika.parseToString(file.toFile());
                addText(blocks, text, null, "TEXT");
            }
            validate(blocks);
            ParsedDocument result = new ParsedDocument(version, sha, List.copyOf(blocks));
            if (includeVisual) store.json(prefix + "complete.json", result);
            return result;
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException("文档解析未完成：" + e.getMessage(), e); }
        finally {
            try (var paths = Files.walk(dir)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    private void pdf(Path file, String prefix, PdfTextExtractor extractor, List<ParsedDocument.Block> blocks, boolean includeVisual) throws Exception {
        try (PDDocument pdf = PDDocument.load(file.toFile(), MemoryUsageSetting.setupTempFileOnly())) {
            if (pdf.isEncrypted() && !pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("文档禁止提取内容");
            if (pdf.getNumberOfPages() > properties.getMaxPages()) throw new IOException("文档页数超过解析上限，请拆分后上传");
            List<Integer> visualPages = new ArrayList<>();
            for (int i = 0; i < pdf.getNumberOfPages(); i++) {
                var parser = new PDFStreamParser(pdf.getPage(i)); parser.parse();
                long graphics = parser.getTokens().stream().filter(t -> t instanceof Operator op
                        && Set.of("Do", "re", "l", "c", "sh", "BI").contains(op.getName())).count();
                if (graphics > 0) visualPages.add(i);
            }
            if (visualPages.size() > properties.getMaxVisualPages())
                throw new IOException("含图页面超过 " + properties.getMaxVisualPages() + " 页，请拆分文件以控制识别费用");
            // OCR/原文结果先独立落盘，后续视觉或 Embedding 失败重试不重新识别整份文档。
            ParsedDocument text = store.read(prefix + "text.json", ParsedDocument.class);
            if (text == null) {
                List<ParsedDocument.Block> nativeBlocks = new ArrayList<>();
                try (var stream = Files.newInputStream(file)) {
                    for (var page : extractor.extract(stream)) addText(nativeBlocks, page.text(), page.page(), "TEXT");
                }
                text = new ParsedDocument("text", "", nativeBlocks);
                store.json(prefix + "text.json", text);
            }
            blocks.addAll(text.blocks());
            if (!includeVisual) return;
            PDFRenderer renderer = new PDFRenderer(pdf);
            for (int index : visualPages) {
                String pagePrefix = prefix + "page-" + (index + 1);
                ParsedDocument saved = store.read(pagePrefix + ".json", ParsedDocument.class);
                if (saved != null) { blocks.addAll(saved.blocks()); continue; }
                var rect = pdf.getPage(index).getCropBox();
                float scale = Math.min(properties.getRenderDpi() / 72f, 1600f / Math.max(rect.getWidth(), rect.getHeight()));
                visual(prefix, index + 1, png(renderer.renderImage(index, scale)), blocks);
            }
        }
    }
    private void raster(Path file, String prefix, List<ParsedDocument.Block> blocks, boolean includeVisual) throws IOException {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("图片无法解码，请转换为 PNG/JPEG 后上传");
            var reader = readers.next();
            try {
                reader.setInput(input);
                int frames = reader.getNumImages(true);
                if (frames < 1 || frames > properties.getMaxVisualPages()) throw new IOException("图片帧数超过解析上限，请拆分");
                for (int i = 0; i < frames; i++) {
                    if ((long)reader.getWidth(i) * reader.getHeight(i) > 100_000_000L) throw new IOException("图片像素过大，请缩小后上传");
                }
                ParsedDocument text = store.read(prefix + "text.json", ParsedDocument.class);
                if (text == null) {
                    var result = client.ocr(Files.readAllBytes(file), file.getFileName().toString());
                    if (!result.path("pages").isArray() || result.path("pages").size() != frames)
                        throw new IOException("OCR 页数与图片帧数不一致，请转为 PDF 后上传");
                    List<ParsedDocument.Block> recognized = new ArrayList<>();
                    int number = 0;
                    for (var page : result.path("pages")) {
                        number++;
                        if (!"stop".equals(page.path("finish_reason").asText())) throw new IOException("OCR 结果不完整，不能入库");
                        String raw = page.path("text").asText("").replaceAll("(?s)<｜box｜>.*?<｜/box｜>", "")
                                .replaceAll("<｜[^>]+>", "");
                        addText(recognized, raw, number, "TEXT");
                    }
                    text = new ParsedDocument("ocr", "", recognized); store.json(prefix + "text.json", text);
                }
                blocks.addAll(text.blocks());
                if (includeVisual) for (int i = 0; i < frames; i++) {
                    var param = reader.getDefaultReadParam();
                    int step = Math.max(1, (int)Math.ceil(Math.max(reader.getWidth(i), reader.getHeight(i)) / 1600.0));
                    param.setSourceSubsampling(step, step, 0, 0);
                    BufferedImage image = reader.read(i, param);
                    try { visual(prefix, i + 1, png(resize(image)), blocks); }
                    finally { image.flush(); }
                }
            } finally { reader.dispose(); }
        }
    }

    private void visual(String prefix, int page, byte[] png, List<ParsedDocument.Block> blocks) throws IOException {
        String key = prefix + "page-" + page;
        ParsedDocument saved = store.read(key + ".json", ParsedDocument.class);
        if (saved != null) { blocks.addAll(saved.blocks()); return; }
        store.put(key + ".png", png, "image/png");
        String description = client.describeImage(png);
        var block = new ParsedDocument.Block("【模型生成的图像描述，回答时须核对原图】\n" + description, page,
                "VISUAL_DESCRIPTION", key + ".png");
        store.json(key + ".json", new ParsedDocument("visual", "", List.of(block)));
        blocks.add(block);
    }
    private Path convertOffice(Path file, Path dir, String prefix) throws Exception {
        Path output = dir.resolve("source.pdf");
        byte[] cached = store.bytes(prefix + "rendered.pdf");
        if (cached != null) { Files.write(output, cached); return output; }
        OfficePdfConverter.convert(file, dir, properties.getOfficeCommand());
        store.put(prefix + "rendered.pdf", Files.readAllBytes(output), "application/pdf");
        return output;
    }
    private boolean hasEmbeddedVisuals(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return zip.stream().anyMatch(e -> e.getName().startsWith("xl/charts/") || e.getName().startsWith("xl/media/"));
        }
    }
    private void spreadsheet(Path file, List<ParsedDocument.Block> blocks) throws Exception {
        try (Workbook workbook = WorkbookFactory.create(file.toFile(), null, true)) {
            DataFormatter format = new DataFormatter(Locale.ROOT);
            format.setUseCachedValuesForFormulaCells(true); // 不执行外部链接或公式。
            for (Sheet sheet : workbook) {
                List<List<String>> rows = new ArrayList<>();
                for (Row row : sheet) {
                    int end = Math.max(0, row.getLastCellNum());
                    if (end > 256 || rows.size() >= 100000) throw new IOException("表格行列超过解析上限，请拆分");
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < end; i++) cells.add(format.formatCellValue(row.getCell(i)));
                    rows.add(cells);
                }
                table("工作表：" + sheet.getSheetName(), rows, blocks);
            }
        }
    }
    private void wordTables(Path file, List<ParsedDocument.Block> blocks) throws IOException {
        try (var in = Files.newInputStream(file); var doc = new XWPFDocument(in)) {
            for (var table : doc.getTables()) table("Word 表格", table.getRows().stream()
                    .map(r -> r.getTableCells().stream().map(c -> c.getText()).toList()).toList(), blocks);
        }
    }
    static void table(String label, List<List<String>> rows, List<ParsedDocument.Block> blocks) {
        if (rows.isEmpty()) return;
        int width = rows.stream().mapToInt(List::size).max().orElse(0);
        if (width == 0) return;
        String header = row(rows.get(0), width) + "\n" + "| --- ".repeat(width) + "|\n";
        StringBuilder part = new StringBuilder(label + "\n" + header);
        for (int i = 1; i < rows.size(); i++) {
            String next = row(rows.get(i), width) + "\n";
            if (part.length() + next.length() > 4000 && part.length() > label.length() + header.length() + 1) {
                blocks.add(new ParsedDocument.Block(part.toString(), null, "TABLE", null));
                part = new StringBuilder(label + "\n" + header);
            }
            part.append(next);
        }
        blocks.add(new ParsedDocument.Block(part.toString(), null, "TABLE", null));
    }
    static List<List<String>> csv(String input) throws IOException {
        if (input.length() > 8_000_000) throw new IOException("CSV 超过解析上限");
        List<List<String>> rows = new ArrayList<>(); List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder(); boolean quoted = false;
        for (int i = input.startsWith("\uFEFF") ? 1 : 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < input.length() && input.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = !quoted;
            } else if (!quoted && (c == ',' || c == '\n' || c == '\r')) {
                row.add(cell.toString()); cell.setLength(0);
                if (row.size() > 256) throw new IOException("CSV 列数过多");
                if (c != ',') {
                    rows.add(List.copyOf(row)); row.clear();
                    if (rows.size() > 100000) throw new IOException("CSV 行数过多");
                    if (c == '\r' && i + 1 < input.length() && input.charAt(i + 1) == '\n') i++;
                }
            } else cell.append(c);
        }
        if (quoted) throw new IOException("CSV 引号不完整");
        if (!row.isEmpty() || cell.length() > 0) {
            row.add(cell.toString());
            if (row.size() > 256 || rows.size() >= 100000) throw new IOException("CSV 行列超过解析上限");
            rows.add(List.copyOf(row));
        }
        return rows;
    }

    private static String row(List<String> cells, int width) {
        StringBuilder line = new StringBuilder("|");
        for (int i = 0; i < width; i++) line.append(' ').append(i < cells.size()
                ? cells.get(i).replace("|", "\\|").replaceAll("[\\r\\n]+", " ") : "").append(" |");
        return line.toString();
    }
    private void validate(List<ParsedDocument.Block> blocks) throws IOException {
        if (blocks.isEmpty()) throw new IOException("未提取到有效内容，不能标记入库成功");
        if (blocks.stream().mapToLong(b -> b.text().length()).sum() > properties.getMaxTextChars())
            throw new IOException("解析文本超过上限，请拆分后上传");
    }
    private static void addText(List<ParsedDocument.Block> blocks, String text, Integer page, String kind) {
        if (text != null && !text.isBlank()) blocks.add(new ParsedDocument.Block(text, page, kind, null));
    }
    private static BufferedImage resize(BufferedImage image) {
        int longest = Math.max(image.getWidth(), image.getHeight());
        if (longest <= 1600) return image;
        double scale = 1600.0 / longest;
        BufferedImage output = new BufferedImage(Math.max(1, (int)(image.getWidth()*scale)), Math.max(1, (int)(image.getHeight()*scale)), BufferedImage.TYPE_INT_RGB);
        var g = output.createGraphics();
        try { g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, output.getWidth(), output.getHeight()); g.drawImage(image, 0, 0, output.getWidth(), output.getHeight(), null); }
        finally { g.dispose(); }
        return output;
    }
    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); ImageIO.write(image, "png", output);
        if (output.size() > 8 * 1024 * 1024) throw new IOException("页面图片过大，请降低分辨率");
        return output.toByteArray();
    }
}
