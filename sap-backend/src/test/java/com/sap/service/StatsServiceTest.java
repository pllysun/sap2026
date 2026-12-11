package com.sap.service;

import com.sap.mapper.ApiRequestStatMapper;
import com.sap.mapper.CosTrafficMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {
    @Mock CosTrafficMapper cos;
    @Mock ApiRequestStatMapper api;
    @Mock ScheduleUsageService schedule;
    @Mock ApiLogExclusionService exclusions;
    @InjectMocks StatsService service;
    private final LocalDate today = LocalDate.now();
    private final ApiLogExclusionService.Sql filter = new ApiLogExclusionService.Sql("AND endpoint <> ?", List.of("/health"));

    @BeforeEach
    void filter() {
        when(exclusions.sql("endpoint", "http_method")).thenReturn(filter);
    }

    @Test
    void overviewUsesSameExclusionsForBothCountsAndActualScheduleUsage() {
        LocalDate start = today.minusDays(29);
        when(cos.totals(start)).thenReturn(Map.of("UPLOADBYTES", "1234", "downloadbytes", 5));
        when(api.totalRequests(start, filter)).thenReturn(80L);
        when(api.activeUsers(start, filter)).thenReturn(9L);
        when(schedule.activeUsers(30)).thenReturn(7L);
        assertEquals(Map.of("days", 30, "uploadBytes", 1234L, "downloadBytes", 5L,
                "totalRequests", 80L, "activeUsers", 9L, "scheduleUsers", 7L), service.overview(30));
        verify(exclusions).sql("endpoint", "http_method");
        var summary = new ScheduleUsageService.Summary(30, 7, 4, today, List.of(), List.of());
        when(schedule.summary(30)).thenReturn(summary);
        assertSame(summary, service.scheduleUsage(30));
    }

    @Test
    void overviewHandlesNoRecords() {
        LocalDate start = today.minusDays(6);
        when(api.totalRequests(start, filter)).thenReturn(null);
        when(api.activeUsers(start, filter)).thenReturn(null);
        assertEquals(Map.of("days", 7, "uploadBytes", 0L, "downloadBytes", 0L,
                "totalRequests", 0L, "activeUsers", 0L, "scheduleUsers", 0L), service.overview(0));
        verify(cos).totals(start);
    }

    @Test
    void trendNormalizesJdbcDatesAndTimestampsAndFillsGaps() {
        LocalDate start = today.minusDays(2);
        when(cos.trend(start)).thenReturn(List.of(
                Map.of("STATDATE", java.sql.Date.valueOf(start), "UploadBytes", 7, "downloadbytes", "10"),
                Map.of("statDate", today + " 13:00", "uploadBytes", "bad", "downloadBytes", 3L),
                Map.of("statDate", today.plusDays(1), "uploadBytes", 8)));
        when(api.trend(start, filter)).thenReturn(List.of(
                Map.of("statdate", today, "CNT", "3"), Map.of("statDate", "bad"), Map.of()));
        List<String> dates = List.of(start.toString(), today.minusDays(1).toString(), today.toString());
        assertEquals(Map.of("dates", dates, "upload", List.of(7L, 0L, 0L), "download", List.of(10L, 0L, 3L)),
                service.cosTrend(3));
        assertEquals(Map.of("dates", dates, "counts", List.of(0L, 0L, 3L)), service.apiTrend(3));
        assertEquals(7, ((List<?>) service.apiTrend(-1).get("dates")).size());
        assertEquals(7, ((List<?>) service.cosTrend(0).get("dates")).size());
    }

    @Test
    void endpointListsPreserveFiltersAndClampLimits() {
        Map<String, Object> raw = Map.of("USERID", "1", "USERNAME", "甲", "ENDPOINT", "/courses", "HTTPMETHOD", "GET", "CNT", 42);
        when(api.topEndpoints(today, 20, filter)).thenReturn(List.of(raw));
        when(api.byUser(today, 1L, filter)).thenReturn(List.of(raw));
        when(api.detail(today, 1000, filter)).thenReturn(List.of(raw));
        when(api.distinctUsers(filter)).thenReturn(List.of(raw));
        when(api.byEndpoint(today, "/courses", filter)).thenReturn(List.of(raw));
        when(cos.aggByUser(today)).thenReturn(List.of(Map.of("USERID", 1, "username", "甲", "uploadcount", "4",
                "downloadcount", 5L, "uploadbytes", 40L, "downloadbytes", 80L)));
        var endpoints = List.of(Map.of("endpoint", "/courses", "httpMethod", "GET", "cnt", 42L));
        assertEquals(endpoints, service.apiTop(1, 0));
        assertEquals(endpoints, service.apiByUser(1L, 1));
        assertEquals(List.of(Map.of("userId", 1L, "userName", "甲", "endpoint", "/courses", "httpMethod", "GET", "cnt", 42L)),
                service.apiDetail(1, 0));
        assertEquals(List.of(Map.of("userId", 1L, "userName", "甲", "cnt", 42L)), service.apiByEndpoint("/courses", 1));
        assertEquals(List.of(Map.of("userId", 1L, "userName", "甲")), service.users());
        assertEquals(List.of(Map.of("userId", 1L, "userName", "甲", "uploadBytes", 40L, "downloadBytes", 80L,
                "uploadCount", 4L, "downloadCount", 5L)), service.cosByUser(1));
        service.apiTop(1, 9999);
        service.apiDetail(1, 9999);
        verify(api).topEndpoints(today, 100, filter);
        verify(api).detail(today, 5000, filter);
    }
}
