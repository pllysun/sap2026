package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.config.JwProperties;
import com.sap.jw.parser.ExamParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwExamSyncTest {
    private final JwSessionManager sessions = mock(JwSessionManager.class);
    private final JwCredentialService credentials = mock(JwCredentialService.class);
    private final JwHttpSession session = mock(JwHttpSession.class);
    private final JwExamService service = new JwExamService(sessions, credentials, new ExamParser(), new JwProperties());

    JwExamSyncTest() {
        when(sessions.getSession(7L, "demo")).thenReturn(session);
        when(session.getJwglBase()).thenReturn("https://school.invalid");
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> reply(String body) {
        var response = (HttpResponse<String>) mock(HttpResponse.class);
        when(response.body()).thenReturn(body);
        return response;
    }

    @Test void rechecksDefaultTermAfterFirstQueryFailedAndParsesActualExamRows() throws Exception {
        var schedule = reply("""
                <table id="dataList"><tr><th>序号</th></tr><tr><td colspan="8">提示</td></tr>
                <tr><td>1</td><td>上午</td><td>M1</td><td>数学&nbsp;</td><td>9:00</td>
                <td>北楼</td><td>12</td><td>07</td></tr><tr><td>2</td><td>待定</td></tr></table>
                """);
        var term = reply("<option selected value='2026-2027-1'>本学期</option>");
        doThrow(new IOException()).doReturn(term)
                .when(session).get(endsWith("_query"));
        doReturn(reply("登录页"), schedule).when(session).postForm(endsWith("_list"), anyMap());
        var exams = service.getExams(7L,"demo",null);
        verify(session).postForm(endsWith("_list"), eq(Map.of("xnxqid","2026-2027-1","xqlb","")));
        assertEquals(1, exams.size());
        assertEquals("数学", exams.getFirst().getCourseName());
        assertEquals("北楼", exams.getFirst().getRoom());
        assertEquals("07", exams.getFirst().getAdmissionTicket());
        verify(credentials).markSynced(7L,"demo");
    }

    @Test void scriptMentioningTableNameIsNotAnEmptyExamSchedule() throws Exception {
        doReturn(reply("<script>var target = 'dataList';</script>")).when(session).postForm(anyString(), anyMap());
        assertThrows(BusinessException.class, () -> service.getExams(7L,"demo","fall"));
        verifyNoInteractions(credentials);
    }

    @Test void realEmptyScheduleCanBeSyncedWithoutRetry() throws Exception {
        doReturn(reply("<table id='dataList'><tr><td colspan='8'>暂无考试</td></tr></table>"))
                .when(session).postForm(anyString(), eq(Map.of("xnxqid","spring","xqlb","")));
        assertTrue(service.getExams(7L,"demo"," spring ").isEmpty());
        verify(sessions, never()).invalidate(anyLong(), anyString());
        verify(credentials).markSynced(7L,"demo");
    }

    @Test void networkFailureLeavesLastSyncUntouched() throws Exception {
        doThrow(new IOException()).when(session).postForm(anyString(), anyMap());
        assertThrows(BusinessException.class, () -> service.getExams(7L,"demo","fall"));
        verifyNoInteractions(credentials);
    }
}
