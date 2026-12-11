package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.config.JwProperties;
import com.sap.jw.parser.ScheduleParser;
import com.sap.jw.vo.TermVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwScheduleSyncTest {
    private static final String QUERY = """
            <form id="filter" action="/jsxsd/kbcx/kbxx_xzb_ifr">
            <select name="xnxq01id"><option value="">请选择</option><option value="fall">秋</option>
            <option selected value="spring">春</option></select>
            <select name="campus"><option value="1">南校</option></select>
            <input name="mode" value="all"><input type="submit" name="search">
            <input name="show" type="checkbox" checked value="yes"><input type="radio" name="skip">
            </form><iframe src="/jsxsd/kbcx/kbxx_xzb_ifr"></iframe>
            <a href="/jsxsd/kbcx/kbxx_xzb" data-src="/jsxsd/kbcx/kbxx_xzb">查询</a>
            <script src="/js/table.js"></script><script>const path='/jsxsd/kbcx/kbxx_xzb_ifr';</script>
            """;
    private static final String CLASSES = """
            {"code":0,"metadata":{},"rows":[{"kcmc":"数学","skxq":"星期二","jc":"3-4","zc":"1-16周"},
            {"kc":"缺少时间","day":"3"},{"kc":"缺少星期","section":"1-2"},null,{}]}
            """;
    private final JwSessionManager sessions = mock(JwSessionManager.class);
    private final JwCredentialService credentials = mock(JwCredentialService.class);
    private final JwCalendarService calendars = mock(JwCalendarService.class);
    private final JwHttpSession session = mock(JwHttpSession.class);
    private final JwScheduleService service = new JwScheduleService(
            sessions, credentials, new ScheduleParser(), calendars, new JwProperties());

    @BeforeEach void init() {
        when(sessions.getSession(9L,"demo")).thenReturn(session);
        when(session.getJwglBase()).thenReturn("https://school.invalid");
    }

    @SuppressWarnings("unchecked")
    private static <T> HttpResponse<T> reply(T body) {
        var response = (HttpResponse<T>) mock(HttpResponse.class);
        when(response.body()).thenReturn(body);
        when(response.statusCode()).thenReturn(200);
        return response;
    }

    private void serve(String fragment, String html) throws Exception {
        doReturn(reply(html.getBytes(StandardCharsets.UTF_8))).when(session)
                .getFollow(contains(fragment), eq(6), anyMap());
    }

    @Test void loadsSelectedTermAndValidRowsFromParentForm() throws Exception {
        serve("kbxx_xzb", QUERY);
        doReturn(reply(CLASSES)).when(session).postForm(endsWith("/kbxx_xzb_ifr"), anyMap(), anyMap());
        when(calendars.getSemesterStart(9L,"demo","spring")).thenReturn("2026-02-23");
        var schedule = service.getSchedule(9L, "demo", null);
        verify(session).postForm(endsWith("/kbxx_xzb_ifr"),
                eq(Map.of("xnxq01id","spring","campus","1","mode","all","show","yes")),
                argThat(h -> "XMLHttpRequest".equals(h.get("X-Requested-With"))));
        assertEquals("spring", schedule.getTerm());
        assertEquals("2026-02-23", schedule.getSemesterStartDate());
        assertEquals(List.of("fall","spring"), schedule.getTerms().stream().map(TermVO::getValue).toList());
        assertFalse(schedule.getTerms().getFirst().isCurrent());
        assertTrue(schedule.getTerms().getLast().isCurrent());
        assertEquals(1, schedule.getCourses().size());
        assertEquals(2, schedule.getCourses().getFirst().getDay());
        assertEquals(List.of(3,4), schedule.getCourses().getFirst().getNodes());
        verify(credentials).markSynced(9L,"demo");
    }

    @Test void historicalIframeMustNotReturnCoursesFromTheDefaultTerm() throws Exception {
        serve("?viweType=", QUERY);
        doReturn(reply(CLASSES)).when(session).postForm(contains("kbxx_xzb_ifr"), eq(Map.of("xnxq01id","fall")));
        var schedule = service.getSchedule(9L,"demo"," fall ");
        assertEquals("fall", schedule.getTerm());
        assertEquals("数学", schedule.getCourses().getFirst().getName());
        assertTrue(schedule.getTerms().getFirst().isCurrent());
        assertFalse(schedule.getTerms().getLast().isCurrent());
        verify(session).postForm(contains("kbxx_xzb_ifr?xnxq01id=fall"), eq(Map.of("xnxq01id","fall")));
    }

    @Test void ifAllAliasesFailResubmitsSelectedTermToPrimaryPage() throws Exception {
        serve("?viweType=", QUERY);
        serve("?viweType=0&xnxq01id=spring", CLASSES);
        var schedule = service.getSchedule(9L,"demo",null);
        assertEquals("spring", schedule.getTerm());
        assertEquals("数学", schedule.getCourses().getFirst().getName());
        verify(sessions, never()).invalidate(anyLong(),anyString());
    }

    @Test void alternateSpellingCanReturnAnExplicitEmptyWeek() throws Exception {
        serve("?viewType=0", "没有符合条件的数据");
        var result = service.getSchedule(9L, "demo","fall");
        assertTrue(result.getCourses().isEmpty());
        assertEquals("fall", result.getTerm());
        verify(credentials).markSynced(9L,"demo");
    }

    @Test void historicalPostCanReturnPracticeOnlySchedule() throws Exception {
        var remarks = """
                <table id="kbtable"><tr><th>备注</th><td>综合 实习 李,李,王 3-5周 甲班；
                军训 6周;实践 张、王 乙班;待定</td></tr></table>
                """;
        doReturn(reply(remarks)).when(session).postForm(endsWith("xskb_list.do"),
                eq(Map.of("viweType","0","xnxq01id","fall")), anyMap());
        var result = service.getSchedule(9L,"demo","fall");
        assertTrue(result.getCourses().isEmpty());
        var items = result.getRemarks();
        assertEquals(4, items.size());
        assertEquals("综合 实习", items.getFirst().getName());
        assertEquals("李,王", items.getFirst().getTeacher());
        assertEquals("3-5周", items.getFirst().getWeeks());
        assertEquals("军训", items.get(1).getName());
        assertEquals("乙班", items.get(2).getClazz());
        assertEquals("待定", items.getLast().getRaw());
    }

    @Test void emptyShellCannotOverwriteSyncedSchedule() throws Exception {
        serve("?viweType=", "<table id='kbtable'><tr><td></td></tr></table>");
        assertTrue(assertThrows(BusinessException.class,
                () -> service.getSchedule(9L,"demo",null)).getMessage().contains("格式"));
        verifyNoInteractions(credentials);
        verify(sessions, never()).invalidate(anyLong(),anyString());
    }

    @Test void unchangedLoginPageOnlyRetriesOnce() throws Exception {
        serve("?viweType=", "欢迎登录教务系统");
        assertTrue(assertThrows(BusinessException.class,
                () -> service.getSchedule(9L,"demo",null)).getMessage().contains("登录未完成"));
        verify(sessions).invalidate(9L,"demo");
        verify(sessions,times(2)).getSession(9L,"demo");
        verifyNoInteractions(credentials);
    }

    @Test void fetchFailureDoesNotAdvanceSyncTimestamp() throws Exception {
        doThrow(new IOException()).when(session).getFollow(anyString(),eq(6),anyMap());
        assertTrue(assertThrows(BusinessException.class,
                () -> service.getSchedule(9L,"demo",null)).getMessage().contains("获取课表失败"));
        verifyNoInteractions(credentials);
    }
}
