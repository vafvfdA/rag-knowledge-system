package com.yizhaoqi.smartpai.service.parse;
import com.yizhaoqi.smartpai.config.KnowledgeParsingProperties;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;
class AttachmentPagePreparerTest {
    @Test void multiFrameTiffBecomesOnePagePerFrame() throws Exception {
        var bytes=new ByteArrayOutputStream();var writer=ImageIO.getImageWritersByFormatName("TIFF").next();
        try(var output=ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(output);writer.prepareWriteSequence(null);
            for(int i=0;i<2;i++)writer.writeToSequence(new javax.imageio.IIOImage(new BufferedImage(80,60,BufferedImage.TYPE_INT_RGB),null,null),null);
            writer.endWriteSequence();
        } finally {writer.dispose();}
        var result=new AttachmentPagePreparer(new KnowledgeParsingProperties()).prepare(bytes.toByteArray(),"tiff","rich_layout_recognition");
        assertEquals(2,result.pages());try(var pdf=PDDocument.load(result.bytes())){assertEquals(2,pdf.getNumberOfPages());}
    }
    @Test void countsTheSubmittedPdfAndRejectsDamagedOrOverLimitBeforePaidUpload() throws Exception {
        var config=new KnowledgeParsingProperties();config.setMaxPages(2);var service=new AttachmentPagePreparer(config);
        var out=new ByteArrayOutputStream();
        try(var pdf=new PDDocument()){pdf.addPage(new PDPage());pdf.addPage(new PDPage());pdf.save(out);}
        var result=service.prepare(out.toByteArray(),"pdf","rich_layout_recognition");assertEquals(2,result.pages());assertArrayEquals(out.toByteArray(),result.bytes());
        config.setMaxPages(1);assertThrows(IOException.class,()->service.prepare(out.toByteArray(),"pdf","text_recognition"));
        assertThrows(IOException.class,()->service.prepare(new byte[]{1,2},"pdf","text_recognition"));
    }
    @Test void imageBecomesOnePdfPageAndTextIsFree() throws Exception {
        var service=new AttachmentPagePreparer(new KnowledgeParsingProperties());var out=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(100,80,BufferedImage.TYPE_INT_RGB),"png",out);
        var result=service.prepare(out.toByteArray(),"png","rich_layout_recognition");assertEquals(1,result.pages());assertEquals("pdf",result.extension());
        try(var pdf=PDDocument.load(result.bytes())){assertEquals(1,pdf.getNumberOfPages());}
        var text="hello".getBytes();var free=service.prepare(text,"txt","user_data");assertEquals(0,free.pages());assertArrayEquals(text,free.bytes());
    }
}
