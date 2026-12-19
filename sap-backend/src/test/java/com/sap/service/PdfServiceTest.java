package com.sap.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PdfService 是纯计算（commonmark + openhtmltopdf），不依赖外部 mapper，直接真实调用。
 */
class PdfServiceTest {

    private final PdfService service = new PdfService();

    @Test
    void markdownToPdf_returnsNonEmptyBytes() throws Exception {
        byte[] bytes = service.markdownToPdf("我的笔记标题",
                "# 一级标题\n\n这是正文段落，包含**加粗**和`代码`。\n\n- 列表项1\n- 列表项2");
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
        // PDF 文件头魔数 %PDF
        assertEquals('%', bytes[0]);
        assertEquals('P', bytes[1]);
        assertEquals('D', bytes[2]);
        assertEquals('F', bytes[3]);
    }

    @Test
    void markdownToPdf_withTable_renders() throws Exception {
        String md = "## 表格\n\n| 列1 | 列2 |\n| --- | --- |\n| a | b |\n";
        byte[] bytes = service.markdownToPdf("表格标题", md);
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }

    @Test
    void markdownToPdf_emptyContent_stillProducesPdf() throws Exception {
        byte[] bytes = service.markdownToPdf("空内容", "");
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }

    @Test
    void markdownToPdf_nullTitle_usesDefault() throws Exception {
        byte[] bytes = service.markdownToPdf(null, "正文");
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }

    @Test
    void markdownToPdf_titleWithXmlSpecialChars_escaped() throws Exception {
        byte[] bytes = service.markdownToPdf("<标题> & \"引号\"", "内容");
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }

    @Test
    void markdownToPdf_withImageAndBreaks_sanitizedXhtml() throws Exception {
        String md = "正文\n\n![alt](http://example.com/a.png)\n\n---\n\n换行后内容";
        byte[] bytes = service.markdownToPdf("图片", md);
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }

    @Test
    void missingOrUnreadableBundledFontsStillProduceAReadableDocument() throws Exception {
        for (boolean unavailable : java.util.List.of(true,false)) {
            try (var fonts = org.mockito.Mockito.mockConstruction(org.springframework.core.io.ClassPathResource.class,
                    (font,context) -> {
                        if (unavailable) org.mockito.Mockito.when(font.exists()).thenReturn(false);
                        else org.mockito.Mockito.when(font.exists()).thenThrow(new IllegalStateException("font not readable"));
                    })) {
                var fallback = new PdfService(null);
                byte[] result = fallback.markdownToPdf("作业","## Practice\n\nWeek 1");
                assertEquals(1,fonts.constructed().size());
                try (var pdf = PDDocument.load(result)) {
                    assertEquals(1,pdf.getNumberOfPages());
                    assertTrue(new PDFTextStripper().getText(pdf).contains("Practice"));
                }
            }
        }
    }

    @Test
    void embeddedNotoPreservesChineseTitleBodyAndFooterWithoutSystemFonts() throws Exception {
        var fallback = new PdfService(null);
        byte[] result = fallback.markdownToPdf("学习小组作业", "## 中文练习\n\n完成第一题");
        try (var pdf = PDDocument.load(result)) {
            var text = new PDFTextStripper().getText(pdf);
            assertTrue(text.contains("学习小组作业"),text);
            assertTrue(text.contains("中文练习"),text);
            assertTrue(text.contains("完成第一题"),text);
            assertTrue(text.contains("软件协会"),text);
            var resources = pdf.getPage(0).getResources();
            boolean found = false;
            for (var name : resources.getFontNames()) {
                var font = resources.getFont(name);
                if (font.getName().contains("Noto")) {
                    assertTrue(font.isEmbedded());
                    assertFalse(font.isDamaged());
                    found = true;
                }
            }
            assertTrue(found);
        }
    }

    @Test
    void defaultFontSelectionKeepsChineseTextReadable() throws Exception {
        var result = service.markdownToPdf("笔记","第二周作业");
        try (var pdf = PDDocument.load(result)) {
            assertTrue(new PDFTextStripper().getText(pdf).contains("第二周作业"));
        }
    }

    @Test
    void missingSystemFontFallsBackToEmbeddedNoto(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var missing = new PdfService(dir.resolve("missing.ttf").toFile());
        byte[] result = missing.markdownToPdf("练习","中文正文");
        try (var pdf = PDDocument.load(result)) {
            assertTrue(new PDFTextStripper().getText(pdf).contains("中文正文"));
        }
    }

    @Test
    void englishOnlyPdfDoesNotEmbedTheFullCjkFont() throws Exception {
        var result = new PdfService(null).markdownToPdf("Notes","Hello");
        assertTrue(result.length < 100_000);
        try (var pdf = PDDocument.load(result)) {
            assertTrue(new PDFTextStripper().getText(pdf).contains("Hello"));
        }
    }
}
