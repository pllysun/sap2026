package com.sap.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.service.AppAccessService;
import com.sap.service.AppDownloadService;
import com.sap.service.CosService;
import com.sap.service.TrafficService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FileControllerWorkflowTest {
    final CosService cos = mock(CosService.class);
    final AppDownloadService apps = mock(AppDownloadService.class);
    final TrafficService traffic = mock(TrafficService.class);
    final HttpURLConnection connection = mock(HttpURLConnection.class);
    static final String URL = "https://files.example.org/uploads/notes.pdf";
    final FileController files = new FileController() {
        @Override HttpURLConnection openConnection(URI uri) {
            assertEquals(URL, uri.toString());
            return connection;
        }
    };

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(files, "cosService", cos);
        ReflectionTestUtils.setField(files, "appAccessService", mock(AppAccessService.class));
        ReflectionTestUtils.setField(files, "appDownloads", apps);
        ReflectionTestUtils.setField(files, "trafficService", traffic);
        when(cos.isAllowedPublicHost("files.example.org")).thenReturn(true);
    }

    @Test
    void guestCanUploadSupportedImagesAndGetsClearErrorsForInvalidContent() throws Exception {
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getRoleList).thenReturn(List.of("4"));
            var pictures = Map.of(
                    "img.PNG", new byte[]{-119,80,78,71,13,10,26,10,0,0,0,0},
                    "img.jpeg", new byte[]{-1,-40,-1,0,0,0,0,0,0,0,0,0},
                    "img.gif", "GIF89a000000".getBytes(),
                    "img.webp", "RIFF0000WEBP".getBytes());
            for (var entry : pictures.entrySet()) {
                var image = new MockMultipartFile("file", entry.getKey(), null, entry.getValue());
                assertEquals(200, files.upload(image).getCode());
                verify(cos).upload(image);
            }
            var invalid = new MockMultipartFile("file", "invalid.png", null, new byte[15]);
            var document = new MockMultipartFile("file", "document.pdf", null, new byte[15]);
            var unreadable = mock(MultipartFile.class);
            when(unreadable.getOriginalFilename()).thenReturn("bad.jpg");
            when(unreadable.getInputStream()).thenThrow(new IOException("read failed"));
            assertEquals(400, assertThrows(BusinessException.class, () -> files.upload(invalid)).getCode());
            assertEquals(403, assertThrows(BusinessException.class, () -> files.upload(document)).getCode());
            assertThrows(BusinessException.class, () -> files.upload(unreadable));
            assertEquals(400, files.batchUpload(null).getCode());
            assertNotEquals(200, files.batchUpload(new MultipartFile[11]).getCode());
            verify(cos, times(4)).upload(any());
        }
    }

    @Test
    void downloadStreamsBytesAndReleasesConnectionOnSizeOrReadFailures() throws Exception {
        when(connection.getContentLengthLong()).thenReturn(3L, 31L * 1024 * 1024, -1L);
        when(connection.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[]{1,2,3})).thenThrow(new IOException("offline"));
        var ok = new MockHttpServletResponse();
        files.download(URL, "week 1.pdf", ok);
        assertArrayEquals(new byte[]{1,2,3}, ok.getContentAsByteArray());
        assertEquals("application/octet-stream", ok.getContentType());
        assertTrue(ok.getHeader("Content-Disposition").contains("week%201.pdf"));
        var large = new MockHttpServletResponse();
        files.download(URL, "large", large);
        assertEquals(413, large.getStatus());
        var failed = new MockHttpServletResponse();
        files.download(URL, "offline", failed);
        assertEquals(500, failed.getStatus());
        verify(connection, times(3)).disconnect();
        verify(connection, times(2)).getInputStream();
    }

    @Test
    void linksAndRedirectsUseRecordedSizeOrReadHeadersAndCountEachDownloadOnce() throws Exception {
        when(traffic.sizeOf(URL)).thenReturn(12L, -1L, -1L);
        when(connection.getContentLengthLong()).thenReturn(35L);
        var redirect = new MockHttpServletResponse();
        files.go(URL, "a", redirect);
        assertEquals(URL, redirect.getRedirectedUrl());
        verify(traffic).recordDownload(12L);
        assertEquals(Map.of("url", URL), files.downloadLink(Map.of("url", URL)).getData());
        verify(connection).setRequestMethod("HEAD");
        verify(traffic).recordDownload(35L);
        doThrow(new java.net.ProtocolException()).when(connection).setRequestMethod("HEAD");
        var failed = mock(jakarta.servlet.http.HttpServletResponse.class);
        doThrow(new IOException()).when(failed).sendRedirect(URL);
        files.go(URL, "a", failed);
        verify(failed).setStatus(500);
        verify(traffic).recordDownload(0L);
        verify(connection, times(2)).disconnect();
        var invalid = new MockHttpServletResponse();
        files.go("not a URL", "a", invalid);
        assertEquals(400, invalid.getStatus());
        var unknown = new MockHttpServletResponse();
        files.go("https://other.example.org/a", "a", unknown);
        assertEquals(403, unknown.getStatus());
        assertThrows(BusinessException.class, () -> files.downloadLink(Map.of("url", "not a URL")));
        assertThrows(BusinessException.class, () -> files.downloadLink(Map.of("url", "https://other.example.org/a")));
    }

    @Test
    void oldAppDownloadsDelegateToCurrentPackageAndReportStorageFailures() throws Exception {
        var request = new MockHttpServletRequest();
        String app = "/api/app/download/current";
        when(apps.isLegacyDownload(app)).thenReturn(true);
        doThrow(new IOException()).doThrow(new IOException()).doNothing().when(apps).legacy(eq(app), eq(9L), same(request), any());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(9L);
            var first = new MockHttpServletResponse();
            var second = new MockHttpServletResponse();
            files.go(app, "app.apk", first);
            files.download(app, "app.apk", second);
            assertEquals(502, first.getStatus());
            assertEquals(502, second.getStatus());
            var redirect = new MockHttpServletResponse();
            var download = new MockHttpServletResponse();
            files.go(app, "app.apk", redirect);
            files.download(app, "app.apk", download);
            verify(apps).legacy(app, 9L, request, redirect);
            verify(apps).legacy(app, 9L, request, download);
            assertEquals(200, redirect.getStatus());
            assertEquals(200, download.getStatus());
            assertThrows(BusinessException.class, () -> files.downloadLink(Map.of("url", app)));
            verifyNoInteractions(connection);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
