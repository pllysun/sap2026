package com.sap.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sap.BaseUnitTest;
import com.sap.entity.SysLog;
import com.sap.mapper.SysLogMapper;
import com.sap.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SysLogReportingTest extends BaseUnitTest {
    final SysLogMapper logs = mock(SysLogMapper.class);
    final LogDailyStatsService daily = mock(LogDailyStatsService.class);
    final ApiLogExclusionService rules = mock(ApiLogExclusionService.class);
    final LogAnalyticsService analytics = mock(LogAnalyticsService.class);
    final SysLogController controller = new SysLogController();

    SysLogReportingTest() {
        ReflectionTestUtils.setField(controller, "sysLogService", new SysLogService(logs, daily, rules));
        ReflectionTestUtils.setField(controller, "analytics", analytics);
        ReflectionTestUtils.setField(controller, "exclusions", rules);
    }

    @Test
    void annualReportMergesSameDayAndFillsMissingLeapYearDates() {
        var day = LocalDate.of(2024, 2, 29);
        when(daily.counts(LocalDate.of(2024,1,1), LocalDate.of(2025,1,1))).thenReturn(List.of(
                Map.of("stat_date", day, "call_count", 9L), Map.of("stat_date", day, "call_count", 4L)));
        var rows = (List<?>) controller.calendarYear(2024).getData();
        assertEquals(366, rows.size());
        assertEquals(List.of("2024-02-29", 13L), rows.get(59));
        assertEquals(List.of("2024-03-01", 0L), rows.get(60));
        assertEquals(List.of("2024-12-31", 0L), rows.getLast());
    }

    @Test
    void filteringKeepsBusinessOperationAndHttpMethodAlongsideGlobalRules() {
        when(rules.sql(any(), any())).thenReturn(new ApiLogExclusionService.Sql(
                " AND NOT (endpoint=? AND http_method=?)", List.of("/api/ping", "GET")));
        when(logs.selectPage(any(), any())).thenAnswer(call -> {
            LambdaQueryWrapper<SysLog> query = call.getArgument(1);
            assertTrue(query.getSqlSegment().contains("operation_type"));
            assertTrue(query.getParamNameValuePairs().values().containsAll(List.of("上传文件", "POST", "/api/ping", "GET")));
            return call.getArgument(0);
        });
        var page = (Page<?>) controller.list(2, 10, "上传文件", "POST").getData();
        assertEquals(2, page.getCurrent());
        assertEquals(10, page.getSize());
        var day = LocalDate.of(2026,1,1);
        Map<String, Object> result = Map.of("total", 3L, "records", List.of());
        when(analytics.query("endpoint", true, "WEB", 12L, "/api/file/upload", "POST", day, day, 1, 30)).thenReturn(result);
        assertEquals(result, controller.explore("endpoint", true, "WEB", 12L, "/api/file/upload", "POST", day, day, 1, 30).getData());
    }

    @Test
    void ruleEditorReflectsCurrentPermissionsAndReturnsPersistedRules() {
        var list = List.of(new ApiLogExclusionService.Rule("/api/ping", "GET"));
        when(rules.rules()).thenReturn(list);
        when(rules.replace(list)).thenReturn(list);
        try (var login = mockStatic(StpUtil.class)) {
            assertEquals(Map.of("rules", list, "canEdit", false), controller.exclusions().getData());
            login.when(() -> StpUtil.hasRole("1")).thenReturn(true);
            assertEquals(Map.of("rules", list, "canEdit", true), controller.exclusions().getData());
            assertEquals(list, controller.saveExclusions(list).getData());
        }
    }

    @Test
    void gradeHistoryShowsPositionToVisitorsButOnlyMembersGetAccountIdentifiers() {
        var terms = mock(TermService.class);
        var endpoint = new TermController();
        ReflectionTestUtils.setField(endpoint, "termService", terms);
        Map<String, Object> term = Map.of("positionName", "负责人", "studentId", "20260012", "userId", 12L);
        when(terms.listByGradePaged("2026", 1, 40)).thenAnswer(inv -> {
            var page = new Page<Map<String, Object>>(1, 40, 1);
            page.setRecords(List.of(term));
            return page;
        });
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getRoleList).thenReturn(List.of("4"));
            var visitor = (Page<?>) endpoint.list("2026", 1, 40).getData();
            assertEquals(List.of(Map.of("positionName", "负责人")), visitor.getRecords());
            login.when(StpUtil::getRoleList).thenReturn(List.of("3"));
            var member = (Page<?>) endpoint.list("2026", 1, 40).getData();
            assertEquals(List.of(term), member.getRecords());
        }
    }
}
