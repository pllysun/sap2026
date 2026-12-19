package com.sap.jw.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.jw.service.AcademicCalendarStore;
import com.sap.service.AppAccessService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AcademicCalendarControllerTest {
    @Test
    void readersUseTheSharedCalendarAndManualUpdatesRecordTheOperator() {
        var store = mock(AcademicCalendarStore.class);
        var access = mock(AppAccessService.class);
        var controller = new AcademicCalendarController(store, access);
        var term = "2026-2027-1";
        var entry = new AcademicCalendarStore.Entry(term, "2026-09-07", "SCHOOL", null);
        when(store.list()).thenReturn(List.of(entry));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertEquals(List.of(entry), controller.list().getData());
            verify(access).requireBasicAccess(7L);
            assertEquals(List.of(entry), controller.adminList().getData());
            assertEquals(200, controller.save(new AcademicCalendarController.Update(term, "2026-09-14")).getCode());
            verify(store).save(term, "2026-09-14", true, 7L);
            assertEquals(200, controller.delete(term).getCode());
            verify(store).delete(term);
        }
    }
}
