package com.yizhaoqi.smartpai.service.parse;

import com.yizhaoqi.smartpai.config.KnowledgeParsingProperties;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Files API 不保证返回页数；将 Office/图片转成实际提交的 PDF 后精确计页。 */
@Service
public class AttachmentPagePreparer {
    private final KnowledgeParsingProperties properties;
    public AttachmentPagePreparer(KnowledgeParsingProperties properties) {this.properties=properties;}
    public record Prepared(byte[] bytes,int pages,String extension) { }
    public Prepared prepare(byte[] source,String extension,String purpose) throws IOException {
        if("user_data".equals(purpose))return new Prepared(source,0,extension);
        Path dir=Files.createTempDirectory("paismart-attachment-");
        try {
            byte[] pdf;
            if("pdf".equals(extension))pdf=source;
            else if(Set.of("doc","docx","ppt","pptx").contains(extension)) {
                Path file=dir.resolve("source."+extension);Files.write(file,source);
                pdf=Files.readAllBytes(OfficePdfConverter.convert(file,dir,properties.getOfficeCommand()));
            } else {
                try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(source));var document=new PDDocument()) {
                    var readers=ImageIO.getImageReaders(stream);
                    if(!readers.hasNext())throw new IOException("无法识别图片格式");
                    var reader=readers.next();
                    try {
                        reader.setInput(stream);int frames=reader.getNumImages(true);checkPages(frames);
                        for(int i=0;i<frames;i++) {
                            long pixels=(long)reader.getWidth(i)*reader.getHeight(i);
                            if(pixels>100_000_000L)throw new IOException("图片像素过多，请缩小后上传");
                            var image=reader.read(i);
                            float scale=Math.min(1f,14400f/Math.max(image.getWidth(),image.getHeight()));
                            var page=new PDPage(new PDRectangle(image.getWidth()*scale,image.getHeight()*scale));document.addPage(page);
                            try(var content=new PDPageContentStream(document,page)) {
                                content.drawImage(LosslessFactory.createFromImage(document,image),0,0,page.getMediaBox().getWidth(),page.getMediaBox().getHeight());
                            }
                        }
                        var out=new ByteArrayOutputStream();document.save(out);pdf=out.toByteArray();
                    } finally {reader.dispose();}
                }
            }
            if(pdf.length>properties.getMaxFileMb()*1024L*1024)throw new IOException("转换后文件过大，请拆分");
            try(var document=PDDocument.load(pdf)) {
                if(document.isEncrypted())throw new IOException("请解除文档密码后上传");
                checkPages(document.getNumberOfPages());return new Prepared(pdf,document.getNumberOfPages(),"pdf");
            }
        } catch(IOException e) {throw e;}
        catch(Exception e) {throw new IOException("附件转换失败，请转为 PDF 后上传",e);}
        finally {try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
    private void checkPages(int pages) throws IOException {
        if(pages<1||pages>properties.getMaxPages())throw new IOException("附件页数超出上限，请拆分");
    }
}
