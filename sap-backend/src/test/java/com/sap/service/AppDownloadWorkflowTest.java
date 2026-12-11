package com.sap.service;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.controller.AppDownloadController;
import com.sap.entity.User;
import com.sap.mapper.UserMapper;
import com.sap.service.mail.MailQueue;
import com.sap.vo.AppVersionVO;
import com.sun.net.httpserver.HttpServer;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppDownloadWorkflowTest {
    @TempDir Path cache;
    final CosService cos = mock(CosService.class);
    final TrafficService traffic = mock(TrafficService.class);
    final AppVersionVO version = new AppVersionVO();
    final byte[] apk = "example-package".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/download/file");
    final AtomicInteger anonymousStatus = new AtomicInteger(403);
    HttpServer server;
    AppDownloadStore store;
    AppDownloadService service;
    AppDownloadController controller;

    @BeforeEach
    void setUp() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        store = new AppDownloadStore(new JdbcTemplate(source), new DataSourceTransactionManager(source));
        store.initialize();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/apk/v9.apk", exchange -> {
            exchange.sendResponseHeaders("HEAD".equals(exchange.getRequestMethod()) ? anonymousStatus.get() : 405, -1);
            exchange.close();
        });
        server.start();
        version.setVersionCode(9);
        version.setSha256(AppDownloadService.hash("example-package"));
        version.setSize(apk.length);
        version.setDownloadUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/apk/v9.apk");
        var versions = mock(AppVersionService.class);
        when(versions.getPublished()).thenReturn(version);
        when(cos.apkKey(version.getDownloadUrl())).thenReturn("apk/v9.apk");
        doAnswer(call -> Files.write(call.getArgument(1, Path.class), apk)).when(cos).cacheApk(eq("apk/v9.apk"), any());
        var users = mock(UserMapper.class);
        var user = new User();
        user.setStatus(1);
        when(users.selectById(7L)).thenReturn(user);
        service = new AppDownloadService(store, versions, cos, users, mock(MailQueue.class), traffic, cache.toString());
        controller = new AppDownloadController(service, store);
    }

    @AfterEach
    void close() {
        service.stop();
        server.stop(0);
        store.db.execute("SHUTDOWN");
    }

    private void warmCache() {
        service.start();
        await().atMost(Duration.ofSeconds(8)).until(() -> Boolean.FALSE.equals(ReflectionTestUtils.getField(service, "warming")));
    }

    @Test
    void preparesVerifiedPackageAndSwitchesFromRedirectToServingTheSameBytes() throws Exception {
        var stale = Files.write(cache.resolve("a".repeat(64) + ".apk"), new byte[]{3});
        var other = Files.writeString(cache.resolve("keep.txt"), "keep");
        warmCache();
        assertFalse(Files.exists(stale));
        assertTrue(Files.exists(other));
        verify(cos).makeApkPrivate("apk/v9.apk");
        when(cos.signedApk("apk/v9.apk", 9)).thenReturn("https://example.org/apk/v9.apk");
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            var issued = new MockHttpServletResponse();
            var ticket = (AppDownloadService.Ticket) controller.ticket(request, issued).getData();
            assertEquals("no-store", issued.getHeader("Cache-Control"));
            var redirect = new MockHttpServletResponse();
            controller.file(ticket.downloadUrl().split("ticket=")[1], request, redirect);
            assertEquals("https://example.org/apk/v9.apk", redirect.getRedirectedUrl());
            var policy = (Map<?, ?>) controller.view(30).getData();
            var mode = (Map<?, ?>) controller.mode(new AppDownloadController.Mode("SERVER", (String) policy.get("revision"))).getData();
            assertEquals("SERVER", mode.get("mode"));
            var response = new MockHttpServletResponse();
            controller.current(request, response);
            assertArrayEquals(apk, response.getContentAsByteArray());
            assertEquals(apk.length, response.getContentLengthLong());
            assertTrue(response.getHeader("Content-Disposition").contains("sap-9.apk"));
            verify(traffic, times(2)).recordDownloadForUser(apk.length, 7L);
            Files.delete(cache.resolve(version.getSha256() + ".apk"));
            assertThrows(java.io.IOException.class, () -> controller.current(request, new MockHttpServletResponse()));
            assertEquals(1L, store.db.queryForObject("SELECT failed_count FROM sys_app_download_day", Long.class));
        }
    }

    @Test
    void refusesInvalidMetadataAndRetriesAfterPrivateAccessIsConfirmed() throws Exception {
        version.setSize(0);
        warmCache();
        verifyNoInteractions(cos);
        version.setSize(apk.length);
        anonymousStatus.set(200);
        warmCache();
        assertNull(ReflectionTestUtils.getField(service, "ready"));
        anonymousStatus.set(403);
        warmCache();
        verify(cos, times(1)).cacheApk(eq("apk/v9.apk"), any());
        assertNotNull(service.issue(7L, request));
        when(cos.isAllowedPublicHost("example.org")).thenReturn(true);
        assertTrue(service.isLegacyDownload("https://example.org/apk/v9.apk"));
        assertTrue(service.isLegacyDownload("/api/app/download/current"));
        assertFalse(service.isLegacyDownload("not a link"));
        when(cos.apkKey("https://example.org/apk/old.apk")).thenReturn("apk/old.apk");
        var error = assertThrows(BusinessException.class, () ->
                service.legacy("https://example.org/apk/old.apk", 7L, request, new MockHttpServletResponse()));
        assertEquals(409, controller.failure(error, request).getStatusCode().value());
        when(cos.signedApk("apk/v9.apk", 9)).thenReturn("https://example.org/redirect");
        var legacy = new MockHttpServletResponse();
        service.legacy("/api/app/download/current", 7L, request, legacy);
        assertEquals("https://example.org/redirect", legacy.getRedirectedUrl());
        service.stop();
        version.setVersionCode(10);
        assertEquals(503, assertThrows(BusinessException.class, () -> service.issue(7L, request)).getCode());
    }

    @Test
    void maintenanceKeepsCurrentPackageAndRecentTicketsOnly() throws Exception {
        warmCache();
        service.refresh();
        verify(cos).cacheApk(eq("apk/v9.apk"), any());
        service.issue(7L, request);
        store.db.update("UPDATE sys_app_download_ticket SET expires_at=?", store.now() - 90_000_000);
        service.issue(7L, request);
        service.pruneTickets();
        assertEquals(1, store.db.queryForObject("SELECT COUNT(*) FROM sys_app_download_ticket", Integer.class));
        assertTrue(store.db.queryForObject("SELECT expires_at FROM sys_app_download_ticket", Long.class) > store.now());
        assertThrows(BusinessException.class, () -> controller.mode(new AppDownloadController.Mode("missing", "old")));
        var revision = (String) store.view(7).get("revision");
        var updated = (Map<?, ?>) controller.settings(new AppDownloadStore.Settings(revision, "test@example.org", 5, 20)).getData();
        assertEquals("COS", updated.get("mode"));
        assertEquals(false, updated.get("autoSwitched"));
    }

    @Test
    void corruptPackageIsDiscardedBeforeAnyDelivery() throws Exception {
        version.setSha256("a".repeat(64));
        warmCache();
        verify(cos, never()).makeApkPrivate(anyString());
        try (var files = Files.list(cache)) {
            assertTrue(files.findAny().isEmpty());
        }
        assertNull(ReflectionTestUtils.getField(service, "ready"));
    }

    @Test
    void reducingDailyLimitSwitchesToServerAndRejectsStaleSettings() {
        store.db.update("UPDATE sys_app_download_policy SET guard_count=12 WHERE id=1");
        String revision = (String) store.view(1).get("revision");
        for (int limit : new int[]{3, 100001}) {
            var invalid = new AppDownloadStore.Settings(revision, "test@example.org", 5, limit);
            assertThrows(BusinessException.class, () -> controller.settings(invalid));
        }
        var settings = new AppDownloadStore.Settings(revision, "test@example.org", 5, 10);
        var updated = (Map<?, ?>) controller.settings(settings).getData();
        assertEquals("SERVER", updated.get("mode"));
        assertEquals(true, updated.get("autoSwitched"));
        assertEquals("test@example.org", updated.get("alertEmail"));
        assertThrows(BusinessException.class, () -> controller.settings(settings));
    }
}
