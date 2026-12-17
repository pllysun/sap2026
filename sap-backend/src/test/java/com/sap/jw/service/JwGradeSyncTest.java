package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.config.JwProperties;
import com.sap.jw.parser.GradeParser;
import com.sap.jw.vo.GradeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JwGradeSyncTest {
    private static final String BASE = "https://school.invalid";
    private static final String FORM = """
            <form id="kscjQueryForm" action="/jsxsd/kscj/cjcx_list">
            <select name="kksj"><option value="">全部</option><option value="2025-2026-1">秋</option>
            <option value="2025-2026-2">春</option><option value="2025-2026-2">春</option></select>
            <select name="xsfs" id="show"><option value="last">最近</option><option selected value="all">全部</option></select>
            <input name="mold" value="normal"><input type="checkbox" name="discard">
            <input type="checkbox" name="retake" value="1" checked><input type="submit" name="button"></form>
            <script src="query.js"></script><script>var url='cjcx_list';</script>
            """;
    private static final String HTML = """
            <table><tr><th>课程名称</th><th>成绩</th></tr><tr><td>数学</td><td>合格</td></tr></table>
            """;
    private final JwHttpSession session = mock(JwHttpSession.class);
    private final JwSessionManager sessions = mock(JwSessionManager.class);
    private final JwCredentialService credentials = mock(JwCredentialService.class);
    private final JwGradeService service = new JwGradeService(sessions, credentials, new GradeParser(), new JwProperties());

    @BeforeEach void init() throws Exception {
        when(sessions.getSession(1L, "demo")).thenReturn(session);
        when(session.getJwglBase()).thenReturn(BASE);
        doReturn(bytes("")).when(session).getFollow(anyString(), eq(6), anyMap());
        doReturn(bytes("")).when(session).getFollow(contains("pageSize=200"), eq(4), anyMap());
    }

    @SuppressWarnings("unchecked")
    private static <T> HttpResponse<T> response(T body) {
        HttpResponse<T> reply = mock(HttpResponse.class);
        when(reply.statusCode()).thenReturn(200);
        when(reply.body()).thenReturn(body);
        when(reply.headers()).thenReturn(HttpHeaders.of(Map.of(), (k,v) -> true));
        return reply;
    }

    private static HttpResponse<byte[]> bytes(String body) {
        return response(body.getBytes(StandardCharsets.UTF_8));
    }

    private static String page(int start, int size, int total) {
        String count = total < 0 ? "" : "\"count\":" + total + ",";
        return IntStream.range(start, start + size)
                .mapToObj(i -> "{\"kch\":\"" + i + "\",\"kc_mc\":\"课程" + i + "\",\"zcjstr\":\"80\"}")
                .collect(Collectors.joining(",", "{\"code\":0," + count + "\"data\":[", "]}"));
    }

    private void ajax(int number, String json) throws Exception {
        doReturn(bytes(json)).when(session).getFollow(contains("pageNum=" + number + "&"), eq(4), anyMap());
    }

    private List<GradeVO> sync() {
        return service.getGrades(1L, "demo");
    }

    private void assertIncomplete() {
        assertTrue(assertThrows(BusinessException.class, this::sync).getMessage().contains("未完整"));
        verifyNoInteractions(credentials);
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 200, 201})
    void onlyRequestsRequiredPagesAndMarksCompletedOnce(int count) throws Exception {
        ajax(1, page(1, Math.min(count, 200), count));
        if (count == 201) ajax(2, page(201, 1, count));
        var grades = sync();
        assertEquals(count, grades.size());
        if (count != 0) assertEquals("课程" + count, grades.getLast().getCourseName());
        verify(session, times(count <= 200 ? 1 : 2)).getFollow(contains("pageSize=200"), eq(4),
                argThat(h -> "XMLHttpRequest".equals(h.get("X-Requested-With"))));
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void serverCapsPageSizeAndOmitsTotalOnSubsequentPages() throws Exception {
        ajax(1, page(1, 2, 3));
        ajax(2, page(3, 1, -1));
        assertEquals(List.of("1", "2", "3"), sync().stream().map(GradeVO::getCourseNo).toList());
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void countMissingRequiresAnExplicitEndPageAndDeduplicatesRows() throws Exception {
        ajax(1, page(1, 2, -1));
        ajax(2, page(2, 2, -1));
        ajax(3, page(0, 0, -1));
        assertEquals(List.of("1", "2", "3"), sync().stream().map(GradeVO::getCourseNo).toList());
        verify(session).getFollow(contains("pageNum=3&"), eq(4), anyMap());
    }

    @Test void secondPageReadFailureKeepsPreviousSyncTime() throws Exception {
        ajax(1, page(1, 200, 201));
        doThrow(new IOException()).when(session).getFollow(contains("pageNum=2&"), eq(4), anyMap());
        assertIncomplete();
        verify(session, never()).postForm(anyString(), anyMap(), anyMap());
    }

    @ParameterizedTest @ValueSource(strings = {"", "not json", "{\"code\":1,\"data\":[]}",
            "{\"code\":0,\"count\":2,\"data\":[]}", "{\"code\":0,\"count\":2,\"data\":[{}]}",
            "{\"code\":0,\"count\":2,\"data\":[null]}", "{\"code\":0,\"count\":-1,\"data\":[]}",
            "{\"code\":0,\"count\":\"bad\",\"data\":[]}"})
    void invalidRemainderCannotReplaceLastSuccessfulSync(String bad) throws Exception {
        ajax(1, page(1, 1, 2));
        ajax(2, bad);
        assertIncomplete();
    }

    @Test void changingTotalsOvershootAndRepeatingPagesFailClosed() throws Exception {
        ajax(1, page(1, 1, 2));
        for (String second : List.of(page(2, 1, 3), page(2, 2, 2), page(1, 1, 2))) {
            ajax(2, second);
            assertIncomplete();
        }
    }

    @Test void fiftyPageLimitNeverSilentlyTruncates() throws Exception {
        for (int n = 1; n <= 50; n++) ajax(n, page(n, 1, 51));
        assertIncomplete();
        verify(session, times(50)).getFollow(contains("pageNum="), eq(4), anyMap());
    }

    @Test void htmlHeaderOnlyIsAShellAndMustNotShadowTheAjaxData() throws Exception {
        var shell = "<table><tr><td>课程名称</td><td>成绩</td></tr></table>";
        doReturn(bytes(shell)).when(session).getFollow(endsWith("cjcx_frm"), eq(6), anyMap());
        assertThrows(BusinessException.class, this::sync);
        verifyNoInteractions(credentials);
        ajax(1, page(1,1,1));
        assertEquals(List.of("课程1"), sync().stream().map(GradeVO::getCourseName).toList());
        verify(credentials).markSynced(1L,"demo");
    }

    @Test void legacyTdHeaderIsExcludedAndExplicitEmptyStateIsAccepted() throws Exception {
        String table = "<table><tr><td>课程名称</td><td>成绩</td></tr>";
        doReturn(bytes(table + "<tr><td>体育</td><td>通过</td></tr></table>"),
                 bytes(table + "<tr><td colspan='2'>暂无成绩</td></tr></table>"))
                .when(session).getFollow(endsWith("cjcx_frm"), eq(6), anyMap());
        assertEquals(List.of("体育"), sync().stream().map(GradeVO::getCourseName).toList());
        assertTrue(sync().isEmpty());
        verify(credentials,times(2)).markSynced(1L,"demo");
    }

    @Test void aFailureMessageMentioningMissingDataDoesNotConfirmZero() throws Exception {
        String failed = "<table><tr><th>课程名称</th><th>成绩</th></tr>"
                + "<tr><td colspan='2'>查询失败，未查询到数据，请稍后重试</td></tr></table>";
        doReturn(bytes(failed)).when(session).getFollow(endsWith("cjcx_frm"), eq(6), anyMap());
        assertIncomplete();
    }

    @Test void explicitAjaxFailureCannotFallThroughToAnEmptyLegacyPage() throws Exception {
        ajax(1, "{\"code\":500,\"count\":0,\"data\":[]}");
        String empty = "<table><tr><th>课程名称</th><th>成绩</th></tr>"
                + "<tr><td colspan='2'>暂无成绩</td></tr></table>";
        doReturn(response(empty)).when(session).postForm(anyString(), anyMap(), anyMap());
        assertIncomplete();
    }

    @Test void legacyFormRetainsDefaultsAndUsesGetOnlyForBlankTerm() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        doReturn(response(""), response(HTML), response("")).when(session)
                .postForm(endsWith("cjcx_list"), anyMap(), anyMap());
        doReturn(bytes(HTML.replace("数学", "英语"))).when(session)
                .getFollow(contains("?kksj=2025-2026-2&"), eq(4), anyMap());
        assertEquals(List.of("数学", "英语"), sync().stream().map(GradeVO::getCourseName).toList());
        verify(session).postForm(eq(BASE + "/jsxsd/kscj/cjcx_list"),
                eq(Map.of("kksj", "2025-2026-1", "xsfs", "all", "mold", "normal", "retake", "1")),
                argThat(h -> BASE.equals(h.get("Origin"))));
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void aFormDefaultingToLatestMustStillRequestEveryAssessment() throws Exception {
        String latest = FORM.replace("selected value=\"all\"", "value=\"all\"")
                .replace("value=\"last\"", "selected value=\"last\"");
        doReturn(bytes(latest)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        var latestOnly = response(HTML);
        var all = response(HTML.replace("</table>", "<tr><td>数学</td><td>不合格</td></tr></table>"));
        when(session.postForm(endsWith("cjcx_list"), anyMap(), anyMap())).thenAnswer(request ->
                "all".equals(request.<Map<String, String>>getArgument(1).get("xsfs")) ? all : latestOnly);
        assertEquals(List.of("合格", "不合格"), sync().stream().map(GradeVO::getScore).toList());
    }

    @Test void oneMissingTermBlocksLegacySync() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        doReturn(response(""), response(HTML), response("维护中")).when(session)
                .postForm(anyString(), anyMap(), anyMap());
        assertIncomplete();
    }

    @Test void emptyResponseForTheWrongTermCannotConfirmAllGrades() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        String emptyAutumn = """
                <select name="kksj"><option value="2025-2026-1" selected>秋</option></select>
                <table><tr><th>课程名称</th><th>成绩</th></tr><tr><td colspan="2">暂无成绩</td></tr></table>
                """;
        // 即使第二个学期也收到 HTTP 200，返回第一个学期的空结果仍代表漏查。
        doReturn(response(""), response(HTML), response(emptyAutumn)).when(session)
                .postForm(anyString(), anyMap(), anyMap());
        assertIncomplete();
    }

    @Test void selectedTermInAllTermsResponseTriggersIndividualQueries() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        String autumn = "<select name='kksj'><option value='2025-2026-1' selected>秋</option></select>" + HTML;
        String spring = autumn.replace("2025-2026-1", "2025-2026-2").replace("秋", "春");
        doReturn(response(autumn), response(autumn), response(spring)).when(session)
                .postForm(anyString(), anyMap(), anyMap());
        assertEquals(List.of("2025-2026-1", "2025-2026-2"), sync().stream().map(GradeVO::getTerm).toList());
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void oneUnreadableRecordCannotBeSkippedInAnOtherwiseValidTerm() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        var truncated = HTML.replace("</table>", "<tr><td>英语</td></tr></table>");
        doReturn(response(""), response(HTML), response(truncated)).when(session)
                .postForm(anyString(), anyMap(), anyMap());
        assertIncomplete();
    }

    @Test void unselectedSemesterOptionsDoNotAssignEveryRowToTheFirstTerm() throws Exception {
        doReturn(bytes(FORM)).when(session).getFollow(endsWith("cjcx_query"), eq(6), anyMap());
        String choices = "<select name='kksj'><option value=''>全部</option>"
                + "<option value='2025-2026-1'>秋</option><option value='2025-2026-2'>春</option></select>";
        doReturn(response(""), response(choices + HTML), response(choices + HTML)).when(session)
                .postForm(anyString(), anyMap(), anyMap());
        assertEquals(List.of("2025-2026-1", "2025-2026-2"), sync().stream().map(GradeVO::getTerm).toList());
    }

    @Test void unpagedFallbackMustAlsoProveCompleteness() throws Exception {
        doReturn(bytes(page(1, 2, 3))).when(session).getFollow(endsWith("cjcx_list"), eq(6), anyMap());
        assertIncomplete();
        doReturn(bytes(page(1, 2, 2))).when(session).getFollow(endsWith("cjcx_list"), eq(6), anyMap());
        assertEquals(2, sync().size());
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void legacyPostAndDirectHtmlBothReadScores() throws Exception {
        doReturn(response(HTML)).when(session).postForm(endsWith("cjcx_list.do"), anyMap(), anyMap());
        assertEquals("合格", sync().getFirst().getScore());
        doReturn(bytes(HTML)).when(session).getFollow(endsWith("cjcx_frm"), eq(6), anyMap());
        assertEquals("数学", sync().getFirst().getCourseName());
        verify(credentials, times(2)).markSynced(1L, "demo");
    }

    @Test void onlyAnExplicitLoginPageTriggersOneRetry() throws Exception {
        assertTrue(assertThrows(BusinessException.class, this::sync).getMessage().contains("格式"));
        verify(sessions, never()).invalidate(anyLong(), anyString());
        doReturn(bytes("欢迎登录教务系统")).when(session).getFollow(endsWith("cjcx_frm"), eq(6), anyMap());
        assertTrue(assertThrows(BusinessException.class, this::sync).getMessage().contains("登录未完成"));
        verify(sessions).invalidate(1L, "demo");
        verifyNoInteractions(credentials);
    }

    @Test void initialNetworkFailureDoesNotMarkSynced() throws Exception {
        doThrow(new IOException("disconnected")).when(session).getFollow(anyString(), eq(6), anyMap());
        assertTrue(assertThrows(BusinessException.class, this::sync).getMessage().contains("获取成绩失败"));
        verifyNoInteractions(credentials);
    }
}
