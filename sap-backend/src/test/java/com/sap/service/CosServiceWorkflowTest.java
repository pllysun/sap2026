package com.sap.service;

import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.model.*;
import com.sap.common.BusinessException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CosServiceWorkflowTest {
    final SettingService settings = mock(SettingService.class);
    final TrafficService traffic = mock(TrafficService.class);
    final CosService cos = new CosService();
    static final String BUCKET = "example-123";
    static final String CDN = "https://files.example.org/";
    static final String KEY = "apk/sap-24.apk";
    static final byte[] BYTES = "example-package".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(cos, "settingService", settings);
        ReflectionTestUtils.setField(cos, "trafficService", traffic);
        ReflectionTestUtils.setField(cos, "maxSize", 512L);
        ReflectionTestUtils.setField(cos, "allowedTypes", "pdf,md");
        when(settings.getValue("cos_secret_id")).thenReturn("example-id");
        when(settings.getValue("cos_secret_key")).thenReturn("example-key");
        when(settings.getValue("cos_bucket_name")).thenReturn(BUCKET);
        when(settings.getValue("cos_region")).thenReturn("cos.ap-nanjing");
        when(settings.getValue("cos_cdn_domain")).thenReturn(CDN + "old-path/");
    }

    @Test
    void storesPrivatePackageWithDigestAndRecordsTrafficOnlyAfterSuccess() {
        var file = new MockMultipartFile("file", "sap.apk", null, BYTES);
        try (var pool = mockConstruction(COSClient.class, (client, context) -> {
            if (context.getCount() == 2) when(client.putObject(any())).thenThrow(new IllegalStateException("unavailable"));
        })) {
            var uploaded = cos.uploadApk(file);
            var capture = ArgumentCaptor.forClass(PutObjectRequest.class);
            verify(pool.constructed().getFirst()).putObject(capture.capture());
            var request = capture.getValue();
            assertEquals(CannedAccessControlList.Private, request.getCannedAcl());
            assertEquals("private, no-store", request.getMetadata().getCacheControl());
            assertEquals(BYTES.length, request.getMetadata().getContentLength());
            assertEquals((long) BYTES.length, uploaded.get("size"));
            assertEquals(AppDownloadService.hash("example-package"), uploaded.get("sha256"));
            assertEquals(CDN + request.getKey(), uploaded.get("url"));
            assertEquals(request.getKey(), cos.apkKey(uploaded.get("url").toString()));
            assertThrows(BusinessException.class, () -> cos.uploadApk(file));
            verify(traffic).recordUpload(BYTES.length, request.getKey(), CDN + request.getKey(), "sap.apk");
            verifyNoMoreInteractions(traffic);
            for (var client : pool.constructed()) verify(client).shutdown();
        }
    }

    @Test
    void invalidUploadsDoNotAllocateStorageClients() throws Exception {
        try (var pool = mockConstruction(COSClient.class)) {
            assertThrows(BusinessException.class, () -> cos.uploadApk(null));
            assertThrows(BusinessException.class, () -> cos.uploadApk(new MockMultipartFile("file", "a.txt", null, BYTES)));
            assertThrows(BusinessException.class, () -> cos.uploadApk(new MockMultipartFile("file", "a.apk", null, new byte[513])));
            var file = mock(MultipartFile.class);
            when(file.getOriginalFilename()).thenReturn("v1.apk");
            when(file.getBytes()).thenThrow(new IOException("offline"));
            assertThrows(BusinessException.class, () -> cos.uploadApk(file));
            when(settings.getValue("cos_bucket_name")).thenReturn(null);
            assertThrows(BusinessException.class, () -> cos.uploadApk(new MockMultipartFile("file", "a.apk", null, BYTES)));
            assertThrows(BusinessException.class, () -> cos.upload(new MockMultipartFile("file", "a.md", null, BYTES)));
            assertThrows(BusinessException.class, cos::testConnection);
            assertTrue(pool.constructed().isEmpty());
        }
    }

    @Test
    void storesHomeworkAssetsWithCacheHeadersAndReportsStorageReadFailures() {
        String key = "uploads/homework/5/2/sample.md";
        String cache = "public, max-age=300";
        assertThrows(IllegalArgumentException.class, () -> cos.putObject(BYTES, "", "image/png", cache));
        try (var pool = mockConstruction(COSClient.class, (client, context) -> {
            if (context.getCount() == 2) when(client.putObject(any())).thenThrow(new IllegalStateException("offline"));
            var metadata = new ObjectMetadata();
            metadata.setContentLength(BYTES.length);
            when(client.getObjectMetadata(BUCKET, key)).thenReturn(metadata);
            when(client.getObject(BUCKET, key)).thenThrow(new IllegalStateException("offline"));
        })) {
            assertEquals(CDN + key, cos.putObject(BYTES, key, "text/markdown", cache));
            var capture = ArgumentCaptor.forClass(PutObjectRequest.class);
            verify(pool.constructed().getFirst()).putObject(capture.capture());
            assertEquals(cache, capture.getValue().getMetadata().getCacheControl());
            assertThrows(BusinessException.class, () -> cos.putObject(BYTES, key, "text/markdown", null));
            assertThrows(BusinessException.class, () -> cos.readUploadObject(CDN + key, 1));
            assertThrows(BusinessException.class, () -> cos.readUploadObject(CDN + key, 512));
            for (var client : pool.constructed()) verify(client).shutdown();
        }
        for (String invalid : java.util.List.of("invalid url", CDN, CDN + KEY)) {
            assertThrows(BusinessException.class, () -> cos.readUploadObject(invalid, 512));
        }
    }

    @Test
    void streamsSignedDownloadToDiskAndNamesTheRequestedVersion(@TempDir Path temp) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/apk", exchange -> {
            exchange.sendResponseHeaders(200, BYTES.length);
            try (var body = exchange.getResponseBody()) { body.write(BYTES); }
        });
        server.start();
        var location = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/apk").toURL();
        try (var pool = mockConstruction(COSClient.class, (client, context) -> {
            when(client.getClientConfig()).thenReturn(mock(ClientConfig.class));
            when(client.generatePresignedUrl(any(GeneratePresignedUrlRequest.class), eq(false))).thenReturn(location);
        })) {
            cos.makeApkPrivate(KEY);
            verify(pool.constructed().getFirst()).setObjectAcl(BUCKET, KEY, CannedAccessControlList.Private);
            assertEquals(location.toString(), cos.signedApk(KEY, 24));
            var capture = ArgumentCaptor.forClass(GeneratePresignedUrlRequest.class);
            verify(pool.constructed().get(1)).generatePresignedUrl(capture.capture(), eq(false));
            var request = capture.getValue();
            assertEquals(KEY, request.getKey());
            assertTrue(request.getResponseHeaders().getContentDisposition().contains("sap-24.apk"));
            var destination = temp.resolve("v24.apk");
            cos.cacheApk(KEY, destination);
            assertArrayEquals(BYTES, Files.readAllBytes(destination));
            for (var client : pool.constructed()) verify(client).shutdown();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void preservesEncodedPathsWhenMappingStoredUrlsToCdn() {
        String path = "uploads/lesson%201.md";
        assertEquals(CDN + path, cos.toCdnUrl("https://example-123.cos.ap-nanjing.myqcloud.com/" + path));
        assertEquals(CDN + path, cos.toCdnUrl(CDN + path));
        assertEquals("not a url", cos.toCdnUrl("not a url"));
        assertThrows(BusinessException.class, () -> cos.apkKey(CDN + path));
        assertThrows(BusinessException.class, () -> cos.apkKey("https://example.org/apk/v1.apk"));
        cos.saveConfig(Map.of("cdnDomain", " files.example.org "));
        verify(settings).updateSetting(argThat(row -> "cos_cdn_domain".equals(row.getSettingKey())
                && "files.example.org".equals(row.getSettingValue())));
    }
}
