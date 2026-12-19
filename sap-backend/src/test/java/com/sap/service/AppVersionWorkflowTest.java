package com.sap.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sap.common.BusinessException;
import com.sap.controller.AppVersionController;
import com.sap.dto.AppAnnouncementDTO;
import com.sap.entity.AppAnnouncement;
import com.sap.entity.Setting;
import com.sap.mapper.AppAnnouncementMapper;
import com.sap.mapper.SettingMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppVersionWorkflowTest {
    @Test
    void publishingChecksVersionOrderAndExposesOnlyControlledDownloadEndpoint() {
        var config = mock(SettingService.class);
        var cos = mock(CosService.class);
        var service = new AppVersionService();
        var controller = new AppVersionController();
        ReflectionTestUtils.setField(controller, "appVersionService", service);
        ReflectionTestUtils.setField(service, "settingMapper", mock(SettingMapper.class));
        ReflectionTestUtils.setField(service, "settingService", config);
        ReflectionTestUtils.setField(service, "cosService", cos);
        var settings = new HashMap<String, String>();
        settings.put("app_version_code", "invalid");
        settings.put("app_apk_size", "invalid");
        when(config.getValue(anyString())).thenAnswer(call -> settings.get(call.getArgument(0)));
        doAnswer(call -> {
            Setting row = call.getArgument(0);
            settings.put(row.getSettingKey(), row.getSettingValue());
            return null;
        }).when(config).updateSetting(any());
        when(cos.toCdnUrl(anyString())).thenAnswer(call -> call.getArgument(0));
        assertEquals("", controller.latest().getData().getDownloadUrl());
        assertEquals(0, controller.current().getData().getSize());

        var file = new MockMultipartFile("file", "app.apk", "application/octet-stream", new byte[]{4, 5});
        String location = "https://example.org/apk/v9.apk";
        when(cos.uploadApk(file)).thenReturn(Map.of("sha256", "d".repeat(64), "url", location, "size", 2L));
        assertThrows(BusinessException.class, () -> controller.publish(file, 9, "v9", "", true, 10));
        verify(cos, never()).uploadApk(any());
        var latest = controller.publish(file, 9, "v9", "新增周作业", true, 6).getData();
        assertEquals(9, latest.getVersionCode());
        assertEquals(6, latest.getMinSupportedVersionCode());
        assertEquals("v9", latest.getVersionName());
        assertTrue(latest.isForceUpdate());
        assertEquals("新增周作业", latest.getChangelog());
        assertEquals(2L, latest.getSize());
        assertEquals("d".repeat(64), latest.getSha256());
        assertEquals("/api/app/download/current", latest.getDownloadUrl());
        assertEquals(location, service.getPublished().getDownloadUrl());
        assertThrows(BusinessException.class, () -> controller.publish(file, 9, "repeat", "", false, 1));
        verify(cos).uploadApk(file);
    }

    @Test
    void announcementsRespectDraftVisibilityAndValidateContentBeforeSaving() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "announcement-test"), AppAnnouncement.class);
        var mapper = mock(AppAnnouncementMapper.class);
        var service = new AppAnnouncementService(mapper);
        var dto = new AppAnnouncementDTO();
        assertThrows(BusinessException.class, () -> service.create(8L, dto));
        dto.setTitle("  新学期  ");
        dto.setContent("字".repeat(10001));
        assertThrows(BusinessException.class, () -> service.create(8L, dto));
        dto.setContent("  周一开课  ");
        dto.setPublished(false);
        var draft = service.create(8L, dto);
        assertEquals("新学期", draft.getTitle());
        assertEquals("周一开课", draft.getContent());
        assertFalse(draft.getPublished());
        var captured = ArgumentCaptor.forClass(AppAnnouncement.class);
        verify(mapper).insert(captured.capture());
        var row = captured.getValue();
        assertEquals(8L, row.getCreatedBy());
        assertNotNull(row.getCreatedAt());
        row.setId(29L);
        when(mapper.selectById(29L)).thenReturn(row);
        when(mapper.selectList(any())).thenAnswer(call -> {
            LambdaQueryWrapper<AppAnnouncement> query = call.getArgument(0);
            boolean publicList = query.getSqlSegment().contains("published");
            if (publicList) assertTrue(query.getParamNameValuePairs().containsValue(true));
            return publicList && !row.getPublished() ? List.of() : List.of(row);
        });
        assertEquals(1, service.adminList().size());
        assertTrue(service.publishedList().isEmpty());
        dto.setPublished(true);
        service.update(29L, dto);
        verify(mapper).updateById(row);
        assertEquals(29L, service.publishedList().getFirst().getId());
        assertThrows(BusinessException.class, () -> service.delete(32L));
        service.delete(29L);
        verify(mapper).deleteById(29L);
    }
}
