package com.sap.jw.service;

import com.sap.jw.client.JwHttpSession;
import com.sap.jw.parser.CalendarParser;
import org.junit.jupiter.api.Test;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwCalendarServiceTest {
    @Test void databaseHitIsSharedWithoutSchoolLogin() {
        AcademicCalendarStore store = mock(AcademicCalendarStore.class);
        JwSessionManager sessions = mock(JwSessionManager.class);
        when(store.find("2026-2027-1")).thenReturn("2026-09-07");
        JwCalendarService service = new JwCalendarService(sessions, new CalendarParser(), store);
        assertEquals("2026-09-07", service.getSemesterStart(1L, "account", "2026-2027-1"));
        assertEquals("2026-09-07", service.getSemesterStart((JwHttpSession) null, "2026-2027-1"));
        verifyNoInteractions(sessions);
    }

    @Test void missingDateFetchedUsingExistingClassSessionAndSaved() throws Exception {
        AcademicCalendarStore store = mock(AcademicCalendarStore.class);
        JwHttpSession session = mock(JwHttpSession.class);
        CalendarParser parser = mock(CalendarParser.class);
        @SuppressWarnings("unchecked") HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(session.getJwglBase()).thenReturn("https://school.test");
        when(session.getFollow(anyString(), eq(6))).thenReturn(response);
        when(response.body()).thenReturn("教学周次".getBytes(StandardCharsets.UTF_8));
        when(parser.parseSemesterStart(anyString(), eq("2025-2026-2"))).thenReturn("2026-03-09");
        JwCalendarService service = new JwCalendarService(mock(JwSessionManager.class), parser, store);
        assertEquals("2026-03-09", service.getSemesterStart(session, "2025-2026-2"));
        verify(store).save("2025-2026-2", "2026-03-09", false, null);
        verify(session).getFollow("https://school.test/jsxsd/jxzl/jxzl_query?xnxq01id=2025-2026-2", 6);
    }

    @Test void storedDatesAndGbkFetchUseSharedCalendarAndIgnoreCacheWriteFailures() throws Exception {
        var store = mock(AcademicCalendarStore.class);
        when(store.list()).thenReturn(java.util.List.of(
                new AcademicCalendarStore.Entry("2025-2026-1", "2025-09-01", "MANUAL", null)));
        var sessions = mock(JwSessionManager.class);
        var http = mock(JwHttpSession.class);
        when(sessions.getSession(7L, "demo")).thenReturn(http);
        @SuppressWarnings("unchecked") HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(http.getJwglBase()).thenReturn("https://school.test");
        when(http.getFollow(anyString(), eq(6))).thenReturn(response);
        String html = """
                <table><tr><th>周次</th></tr><tr><td>第一周</td></tr>
                <tr><td>1</td><td>03月09日</td><td></td><td></td><td></td><td></td><td></td><td></td></tr></table>
                """;
        when(response.body()).thenReturn(html.getBytes(java.nio.charset.Charset.forName("GBK")));
        var service = new JwCalendarService(sessions, new CalendarParser(), store);
        doThrow(new IllegalStateException("readonly")).when(store).save("2025-2026-2", "2026-03-09", false, null);
        assertEquals(java.util.Map.of("2025-2026-1", "2025-09-01"), service.storedDates());
        assertEquals("2026-03-09", service.getSemesterStart(7L, "demo", " 2025-2026-2 "));
        verify(store).save("2025-2026-2", "2026-03-09", false, null);
    }

    @Test void failedFetchCanBeRetriedAndNeverCachesMissingDates() throws Exception {
        var store = mock(AcademicCalendarStore.class);
        var sessions = mock(JwSessionManager.class);
        var http = mock(JwHttpSession.class);
        var service = new JwCalendarService(sessions, new CalendarParser(), store);
        String term = "2025-2026-2";
        assertNull(service.getSemesterStart(7L, "demo", " "));
        assertNull(service.getSemesterStart(http, null));
        assertNull(service.getSemesterStart((JwHttpSession) null, term));
        verifyNoInteractions(sessions);
        when(sessions.getSession(7L, "demo")).thenThrow(new IllegalStateException("unavailable")).thenReturn(http);
        @SuppressWarnings("unchecked") HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(http.getFollow(anyString(), eq(6))).thenThrow(new java.io.IOException("offline")).thenReturn(response);
        when(response.body()).thenReturn(null).thenReturn("no calendar".getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 4; i++) assertNull(service.getSemesterStart(7L, "demo", term));
        verify(store, never()).save(any(), any(), anyBoolean(), any());
    }
}
