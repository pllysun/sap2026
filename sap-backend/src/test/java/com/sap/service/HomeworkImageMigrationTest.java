package com.sap.service;

import com.sap.BaseUnitTest;
import com.sap.common.BusinessException;
import com.sap.entity.StudyMaterial;
import com.sap.mapper.StudyMaterialMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HomeworkImageMigrationTest extends BaseUnitTest {
    @Mock CosService cos;
    @Mock HomeworkImageFetcher fetcher;
    @Mock StudyMaterialMapper materials;
    @Mock StudyService study;
    @InjectMocks HomeworkImageService migration;

    static final String DOC = "https://files.example.org/uploads/week.markdown";
    static final String MD = "图片 ![题目](https://other.example.org/a.png)";

    private void stubImage() throws Exception {
        when(fetcher.fetch(anyString(), anyLong())).thenReturn(new HomeworkImageFetcher.ImageData(new byte[]{4}, "png", "image/png"));
        when(cos.putObject(any(), startsWith("homework-images/"), eq("image/png"), anyString()))
                .thenReturn("https://files.example.org/lesson.png");
    }

    @Test
    void convertsLegacyEncodingsAndPreservesCaptionWhenFileNameMissing() throws Exception {
        stubImage();
        when(cos.readUploadObject(eq(DOC), anyLong())).thenReturn(
                ("\uFEFF" + MD).getBytes(StandardCharsets.UTF_8),
                ("\uFEFF" + MD).getBytes(StandardCharsets.UTF_16LE),
                ("\uFEFF" + MD).getBytes(StandardCharsets.UTF_16BE),
                MD.getBytes(Charset.forName("GB18030")));
        when(cos.putObject(any(), startsWith("uploads/homework/"), anyString(), isNull())).thenAnswer(call -> {
            String output = new String(call.getArgument(0, byte[].class), StandardCharsets.UTF_8);
            assertEquals("图片 ![题目](https://files.example.org/lesson.png)", output);
            return "stored.md";
        });
        for (int week = 1; week <= 4; week++) {
            assertEquals("stored.md", migration.localizeAdminHomework(1L, week, DOC, null).fileUrl());
        }
    }

    @Test
    void doesNotOverwriteNewerHomeworkOrReportUnchangedFilesAsUpdated() throws Exception {
        assertThrows(BusinessException.class, () -> migration.localizeExisting(1L, 0));
        assertNull(migration.localizeAdminHomework(1L, 1, "bad path", null).fileUrl());
        assertNull(migration.localizeAdminHomework(1L, 1, "mailto:test@example.org", null).fileUrl());
        var row = new StudyMaterial();
        row.setId(7L);
        row.setWeek(2);
        row.setActivityId(1L);
        row.setFileType(1);
        row.setFileUrl(DOC);
        when(materials.selectList(any())).thenReturn(List.of(row));
        when(cos.readUploadObject(eq(DOC), anyLong())).thenReturn(MD.getBytes(StandardCharsets.UTF_8));
        stubImage();
        when(cos.putObject(any(), startsWith("uploads/homework/"), anyString(), isNull()))
                .thenReturn("stored.md").thenThrow(new IllegalStateException("storage unavailable"));
        for (String status : List.of("stale", "unchanged")) {
            var summary = migration.localizeExisting(1L, 2);
            assertEquals(0, summary.get("changed"));
            var item = (Map<?, ?>) ((List<?>) summary.get("details")).getFirst();
            assertEquals(status, item.get("status"));
        }
        verify(study).replaceAdminHomeworkFileUrl(row, "stored.md");
    }

    @Test
    void keepsOriginalWhenLongerAssetUrlWouldExceedTheDocumentLimit() throws Exception {
        stubImage();
        String markdown = "![x](https://a.co/x)\n";
        byte[] original = (markdown + " ".repeat(4 * 1024 * 1024 - markdown.length()))
                .getBytes(StandardCharsets.UTF_8);
        when(cos.readUploadObject(eq(DOC), anyLong())).thenReturn(original);
        var result = migration.localizeAdminHomework(1L, 4, DOC, "lesson.md");
        assertEquals(1, result.imagesCopied());
        assertNull(result.fileUrl());
        verify(cos, never()).putObject(any(), startsWith("uploads/homework/"), anyString(), isNull());
    }

    @Test
    void limitsDownloadsAndDeduplicatesIdenticalImagesAcrossDifferentLinks() throws Exception {
        String markdown = IntStream.range(0, 31)
                .mapToObj(n -> "![image](https://other.example.org/" + n + ".png)\n")
                .collect(java.util.stream.Collectors.joining());
        when(cos.readUploadObject(eq(DOC), anyLong())).thenReturn(markdown.getBytes(StandardCharsets.UTF_8));
        stubImage();
        when(cos.putObject(any(), startsWith("uploads/homework/"), anyString(), isNull())).thenReturn("stored.md");
        var result = migration.localizeAdminHomework(1L, 3, DOC, null);
        assertEquals(1, result.imagesCopied());
        assertEquals(1, result.imagesFailed());
        verify(fetcher, times(30)).fetch(anyString(), anyLong());
        verify(cos).putObject(any(), startsWith("homework-images/"), anyString(), anyString());
    }
}
