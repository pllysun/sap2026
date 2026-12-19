package com.sap.service;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.entity.FileObject;
import com.sap.entity.User;
import com.sap.mapper.ApiRequestStatMapper;
import com.sap.mapper.CosTrafficMapper;
import com.sap.mapper.FileObjectMapper;
import com.sap.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TrafficServiceTest {
    @Mock FileObjectMapper files;
    @Mock CosTrafficMapper cos;
    @Mock UserMapper users;
    @Mock ApiRequestStatMapper api;
    @Mock ApiLogExclusionService exclusions;
    @InjectMocks TrafficService service;
    private final LocalDate today = LocalDate.now();

    private MockedStatic<StpUtil> loggedIn() {
        var login = mockStatic(StpUtil.class);
        login.when(StpUtil::isLogin).thenReturn(true);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(42L);
        return login;
    }

    @Test
    void quotaIncludesIncomingBytesAndHandlesUpperCaseAndLargeValues() {
        ReflectionTestUtils.setField(service, "dailyQuotaBytes", 100L);
        ReflectionTestUtils.setField(service, "dailyQuotaCount", 2);
        try (var ignored = loggedIn()) {
            when(cos.userDailyUpload(today, 42L)).thenReturn(Map.of("BYTES", "95", "CNT", 1));
            assertDoesNotThrow(() -> service.checkUploadQuota(5));
            assertTrue(assertThrows(BusinessException.class, () -> service.checkUploadQuota(6)).getMessage().contains("流量"));
            assertThrows(BusinessException.class, () -> service.checkUploadQuota(Long.MAX_VALUE));
            when(cos.userDailyUpload(today, 42L)).thenReturn(Map.of("cnt", 2L));
            assertTrue(assertThrows(BusinessException.class, () -> service.checkUploadQuota(0)).getMessage().contains("次数"));
            when(cos.userDailyUpload(today, 42L)).thenThrow(new IllegalStateException());
            assertDoesNotThrow(() -> service.checkUploadQuota(123));
        }
    }

    @Test
    void uploadRegistrationIsUniqueButEveryTransferIsCounted() {
        User u = new User();
        u.setStudentId("A42");
        when(users.selectById(42L)).thenReturn(u);
        FileObject file = new FileObject();
        file.setSizeBytes(5L);
        when(files.selectByUrl("url")).thenReturn(null, file);
        try (var ignored = loggedIn()) {
            service.recordUpload(5, "key", "url", "file.pdf");
            service.recordUpload(5, "key", "url", "file.pdf");
            ArgumentCaptor<FileObject> captor = ArgumentCaptor.forClass(FileObject.class);
            verify(files).insert(captor.capture());
            FileObject saved = captor.getValue();
            assertEquals("key", saved.getCosKey());
            assertEquals("url", saved.getUrl());
            assertEquals("file.pdf", saved.getFileName());
            assertEquals(5L, saved.getSizeBytes());
            assertEquals(42L, saved.getUploaderId());
            assertEquals("A42", saved.getUploaderName());
            assertNotNull(saved.getCreateTime());
            assertEquals(5, service.sizeOf("url"));
            when(files.insert(any(FileObject.class))).thenThrow(new DuplicateKeyException("url"));
            service.recordUpload(5, "other", "another-url", "two.pdf");
            verify(cos, times(3)).upsert(today, 42L, "A42", "UPLOAD", 5);
            u.setName("王");
            service.recordDownload(42);
            verify(cos).upsert(today, 42L, "王", "DOWNLOAD", 42);
        }
    }

    @Test
    void anonymousAndTicketOwnerAreKeptSeparateAndExclusionsAreHonored() {
        User owner = new User();
        owner.setName("王");
        when(users.selectById(7L)).thenReturn(owner);
        when(exclusions.excludes("/skip", "GET")).thenReturn(true);
        try (var ignored = mockStatic(StpUtil.class)) {
            service.checkUploadQuota(100);
            service.recordDownload(2);
            service.recordDownloadForUser(9, 7L);
            service.recordDownloadForUser(2, 99L);
            service.recordApiRequest("/skip", "GET");
            service.recordApiRequest("/list", "POST");
            verify(cos).upsert(today, 0L, "匿名", "DOWNLOAD", 2);
            verify(cos).upsert(today, 7L, "王", "DOWNLOAD", 9);
            verify(api).upsert(today, 0L, "匿名", "/list", "POST");
            verifyNoMoreInteractions(api, cos);
        }
    }

    @Test
    void failedTelemetryDoesNotInterruptBusinessOperations() {
        when(files.selectByUrl("bad")).thenThrow(new IllegalStateException());
        when(exclusions.excludes(any(), any())).thenThrow(new IllegalStateException());
        when(users.selectById(42L)).thenThrow(new IllegalStateException());
        when(cos.upsert(any(), any(), any(), any(), anyLong())).thenThrow(new IllegalStateException());
        try (var ignored = loggedIn()) {
            assertEquals(-1, service.sizeOf("bad"));
            assertEquals(-1, service.sizeOf("missing"));
            assertDoesNotThrow(() -> service.recordDownloadForUser(5, 42));
            assertDoesNotThrow(() -> service.recordDownload(10));
            assertDoesNotThrow(() -> service.recordUpload(5, "key", "bad", "test"));
            assertDoesNotThrow(() -> service.recordApiRequest("/list", "GET"));
            verifyNoInteractions(api);
        }
    }
}
