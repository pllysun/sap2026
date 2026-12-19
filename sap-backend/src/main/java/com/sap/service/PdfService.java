package com.sap.service;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder;
import com.openhtmltopdf.pdfboxout.PDFontSupplier;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.apache.fontbox.ttf.OTFParser;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.List;

/**
 * Markdown → PDF 转换服务
 * <p>使用 commonmark 解析 Markdown，openhtmltopdf 渲染 PDF</p>
 * <p>内嵌 Noto Sans SC 字体，跨平台支持中文</p>
 */
@Slf4j
@Service
public class PdfService {

    private final Parser parser;
    private final HtmlRenderer renderer;

    private static final String FONT_FAMILY = "Noto Sans SC";
    private static final String CLASSPATH_FONT = "fonts/NotoSansSC-Regular.otf";
    private final File systemFont;

    public PdfService() {
        this(List.of(
                "C:/Windows/Fonts/NotoSansSC-VF.ttf",
                "C:/Windows/Fonts/NotoSansSC-Regular.ttf",
                "/usr/share/fonts/truetype/noto/NotoSansSC-Regular.ttf",
                "/usr/share/fonts/truetype/noto/NotoSansSC-VF.ttf",
                "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc",
                "/usr/local/share/fonts/NotoSansSC-Regular.ttf"
        ).stream().map(File::new).filter(File::isFile).filter(File::canRead).findFirst().orElse(null));
    }

    PdfService(File systemFont) {
        List<Extension> extensions = List.of(TablesExtension.create());
        this.parser = Parser.builder().extensions(extensions).build();
        this.renderer = HtmlRenderer.builder().extensions(extensions).build();
        this.systemFont = systemFont;
    }

    public byte[] markdownToPdf(String title, String markdown) throws Exception {
        Node document = parser.parse(markdown);
        String bodyHtml = sanitizeToXhtml(renderer.render(document));
        boolean cjk = containsCjk(title) || containsCjk(bodyHtml);
        String xhtml = buildXhtml(title, bodyHtml, cjk);
        if (cjk) {
            // TrueType 可按需嵌入字形，优先使用系统中已有的开源中文字体。
            if (systemFont != null) {
                try {
                    return render(xhtml, systemFont);
                } catch (Exception e) {
                    log.warn("[PdfService] 系统字体不可用，改用内嵌中文字体: {}", e.getMessage());
                }
            }
            try {
                var resource = new ClassPathResource(CLASSPATH_FONT);
                if (resource.exists()) return renderWithBundledFont(xhtml, resource);
                log.warn("[PdfService] 缺少内嵌中文字体 {}", CLASSPATH_FONT);
            } catch (Exception e) {
                log.warn("[PdfService] 内嵌中文字体不可用: {}", e.getMessage());
            }
        }
        return render(xhtml, null);
    }

    private static boolean containsCjk(String text) {
        return text != null && text.codePoints().anyMatch(c ->
                Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN
                        || (c >= 0x3000 && c <= 0x30ff) || (c >= 0xff00 && c <= 0xffef));
    }

    private byte[] render(String xhtml, File font) throws Exception {
        try (var pdf = new PDDocument(); var os = new ByteArrayOutputStream()) {
            var builder = new PdfRendererBuilder().usePDDocument(pdf);
            if (font != null) {
                builder.useFont(font, FONT_FAMILY, 400, BaseRendererBuilder.FontStyle.NORMAL, true);
            }
            builder.useFastMode().withHtmlContent(xhtml, null).toStream(os).run();
            return os.toByteArray();
        }
    }

    /**
     * 仓库的 Noto Sans SC 是 CFF OpenType，无法由 PDFBox 2 的 TrueType 子集器处理。
     * 用 FontBox 原样嵌入，在 PDF 1.6 字典中按 OpenType / CIDFontType0 声明。
     * 此字体随仓库发布，字体授权字段为 SIL OFL 1.1。完整字体较大，限制同时处理一份。
     */
    private synchronized byte[] renderWithBundledFont(String xhtml, ClassPathResource resource) throws Exception {
        try (InputStream input = resource.getInputStream();
             var otf = new OTFParser().parse(input);
             var pdf = new PDDocument();
             var os = new ByteArrayOutputStream()) {
            var font = PDType0Font.load(pdf, otf, false);
            var descriptor = font.getFontDescriptor();
            var stream = descriptor.getFontFile2();
            stream.getCOSObject().setName(COSName.SUBTYPE, "OpenType");
            descriptor.setFontFile3(stream);
            descriptor.setFontFile2(null);
            var cid = font.getDescendantFont().getCOSObject();
            cid.setName(COSName.SUBTYPE, "CIDFontType0");
            cid.removeItem(COSName.CID_TO_GID_MAP);
            new PdfRendererBuilder().useFastMode().usePDDocument(pdf).usePdfVersion(1.6f)
                    .useFont(new PDFontSupplier(font), FONT_FAMILY, 400, BaseRendererBuilder.FontStyle.NORMAL, false)
                    .withHtmlContent(xhtml, null).toStream(os).run();
            return os.toByteArray();
        }
    }

    /**
     * 构建完整的 XHTML 文档
     */
    private String buildXhtml(String title, String bodyHtml, boolean cjk) {
        String safeTitle = escapeXml(title != null ? title : (cjk ? "笔记" : "Note"));
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.0 Strict//EN"
                  "http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd">
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head>
                  <meta charset="UTF-8" />
                  <title>%s</title>
                  <style>
                    body {
                      font-family: 'Noto Sans SC', sans-serif;
                      font-size: 12pt;
                      line-height: 1.8;
                      color: #333;
                      margin: 40px;
                    }
                    h1 { font-size: 20pt; margin: 16px 0 8px; border-bottom: 1px solid #ddd; padding-bottom: 6px; }
                    h2 { font-size: 16pt; margin: 14px 0 6px; border-bottom: 1px solid #eee; padding-bottom: 4px; }
                    h3 { font-size: 14pt; margin: 12px 0 6px; }
                    h4 { font-size: 12pt; margin: 10px 0 4px; font-weight: bold; }
                    p  { margin: 6px 0; }
                    code {
                      background: #f5f5f5;
                      padding: 1px 4px;
                      border-radius: 3px;
                      font-size: 10pt;
                    }
                    pre {
                      background: #f6f8fa;
                      color: #24292e;
                      padding: 12px;
                      border-radius: 6px;
                      font-size: 9pt;
                      line-height: 1.5;
                      border: 1px solid #e1e4e8;
                    }
                    pre code { background: none; color: inherit; padding: 0; }
                    blockquote {
                      border-left: 3px solid #8b7355;
                      padding: 6px 12px;
                      margin: 10px 0;
                      background: #faf9f7;
                      color: #666;
                    }
                    table { border-collapse: collapse; width: 100%%; margin: 10px 0; }
                    th, td { border: 1px solid #ddd; padding: 6px 10px; text-align: left; font-size: 10pt; }
                    th { background: #f5f3f0; font-weight: bold; }
                    ul, ol { padding-left: 20px; margin: 6px 0; }
                    li { margin: 3px 0; }
                    hr { border: none; border-top: 1px solid #ddd; margin: 14px 0; }
                    a { color: #8b7355; }
                    img { max-width: 100%%; }
                    .pdf-title {
                      font-size: 22pt;
                      font-weight: bold;
                      text-align: center;
                      margin-bottom: 24px;
                      padding-bottom: 12px;
                      border-bottom: 2px solid #8b7355;
                      color: #222;
                    }
                    .pdf-footer {
                      margin-top: 30px;
                      padding-top: 10px;
                      border-top: 1px solid #eee;
                      font-size: 9pt;
                      color: #999;
                      text-align: center;
                    }
                  </style>
                </head>
                <body>
                  <div class="pdf-title">%s</div>
                  %s
                  <div class="pdf-footer">%s</div>
                </body>
                </html>
                """.formatted(safeTitle, safeTitle, bodyHtml, cjk ? "软件协会 · 知识库" : "Software Association · Knowledge Base");
    }

    private String escapeXml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /**
     * 将 HTML5 转换为合法 XHTML
     */
    private String sanitizeToXhtml(String html) {
        html = html.replaceAll("<br\\s*/?>", "<br />");
        html = html.replaceAll("<hr\\s*/?>", "<hr />");
        html = html.replaceAll("<img([^>]*?)\\s*/?>", "<img$1 />");
        html = html.replaceAll("<input([^>]*?)\\s*/?>", "<input$1 />");
        html = html.replaceAll("<col([^>]*?)\\s*/?>", "<col$1 />");
        html = html.replaceAll("<area([^>]*?)\\s*/?>", "<area$1 />");
        html = html.replaceAll("<embed([^>]*?)\\s*/?>", "<embed$1 />");
        html = html.replaceAll("<source([^>]*?)\\s*/?>", "<source$1 />");
        return html;
    }
}
