package com.sap.jw.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.GlobalExceptionHandler;
import com.sap.jw.client.JwAuthClient;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.client.MfaRequiredException;
import com.sap.jw.client.PendingCas;
import com.sap.jw.config.JwProperties;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.parser.GradeParser;
import com.sap.jw.service.JwCredentialService;
import com.sap.jw.service.JwGradeService;
import com.sap.jw.service.JwGradeRefreshService;
import com.sap.jw.service.JwQualitySessionManager;
import com.sap.jw.service.JwSessionManager;
import com.sap.jw.service.PendingLoginManager;
import com.sap.service.AppAccessService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 实际 HTTP 教务会话到 App / 小程序共用的 JSON 接口。只连接本机的模拟学校。 */
class JwGradeHttpTest {
    private final JwCredentialService credentials = mock(JwCredentialService.class);
    private final List<Integer> pages = new CopyOnWriteArrayList<>();
    private final AtomicReference<Instant> time = new AtomicReference<>(Instant.parse("2026-12-17T10:00:00Z"));
    private final JwAuthClient auth = mock(JwAuthClient.class);
    private final PendingLoginManager pending = new PendingLoginManager();
    private HttpServer school;
    private MockMvc mvc;
    private JwSessionManager sessions;
    private JwHttpSession session;

    @BeforeEach void setUp() throws IOException {
        school = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + school.getAddress().getPort();
        session = new JwHttpSession(2);
        session.configureRoute(new JwHttpSession.Route(false, base, base, base, base, base,
                "", "", base, base, base));
        var properties = new JwProperties();
        sessions = new JwSessionManager(auth, credentials, properties, pending);
        sessions.cache(1L, "demo", session);
        bind(1L, "demo", 21L);
        var clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(ignored -> time.get());
        var controller = new JwController();
        ReflectionTestUtils.setField(controller, "authClient", auth);
        ReflectionTestUtils.setField(controller, "pendingManager", pending);
        ReflectionTestUtils.setField(controller, "credentialService", credentials);
        ReflectionTestUtils.setField(controller, "sessionManager", sessions);
        ReflectionTestUtils.setField(controller, "qualitySessionManager", mock(JwQualitySessionManager.class));
        ReflectionTestUtils.setField(controller, "appAccessService", mock(AppAccessService.class));
        ReflectionTestUtils.setField(controller, "gradeRefreshService", new JwGradeRefreshService(
                new JwGradeService(sessions, credentials, new GradeParser(), properties), credentials, clock));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        school.start();
    }

    @AfterEach void stop() {
        school.stop(0);
    }

    private ResultActions sync() throws Exception {
        return sync(1L, "demo");
    }

    private ResultActions sync(long userId, String account) throws Exception {
        try (var current = mockStatic(StpUtil.class)) {
            current.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return mvc.perform(get("/api/jw/grades").param("account", account)).andExpect(status().isOk());
        }
    }

    private void bind(long userId, String account, long id) {
        var binding = new JwCredential();
        binding.setStatus(1);
        binding.setId(id);
        binding.setJwAccount(account);
        when(credentials.get(userId, account)).thenReturn(binding);
    }

    private static void reply(HttpExchange exchange, String body) throws IOException {
        reply(exchange, 200, body);
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        try (exchange) {
            byte[] bytes = body.getBytes(UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private void report240(String secondPage) {
        school.createContext("/jsxsd/kscj/", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            if (query == null || !query.contains("pageSize=200")) {
                reply(exchange, "");
            } else if (query.contains("pageNum=1&")) {
                pages.add(1);
                reply(exchange, page(rows(1, 200)));
            } else if (query.contains("pageNum=2&")) {
                pages.add(2);
                if (secondPage != null) reply(exchange, page(secondPage));
                // 不发送响应头，等待 JwHttpSession 的真实超时。
            } else {
                reply(exchange, "unexpected page");
            }
        });
    }

    private static String page(String rows) {
        return "{\"code\":0,\"count\":240,\"data\":[" + rows + "]}";
    }

    private static String rows(int first, int last) {
        return IntStream.rangeClosed(first, last)
                .mapToObj(i -> "{\"kch\":\"" + i + "\",\"kc_mc\":\"课程" + i + "\",\"zcj\":78}")
                .collect(Collectors.joining(","));
    }

    @Test void preservesEachAssessmentAndSeparateScoreFlagsInTheOriginalArray() throws Exception {
        report240(rows(201, 233) + """
                ,{"kc_mc":"数学","kch":"00123","zcj":72,"ksxz":"正考"},
                {"kc_mc":"数学","kch":"00123","zcj":72,"ksxz":"补考"},
                {"kc_mc":"数学","kch":"00123","zcj":72,"ksxz":"正考","cjbs":"重修"},
                {"kc_mc":"英语","zcjstr":"优秀","zcj":95},
                {"kc_mc":"体育","zcjstr":"及格"},
                {"kc_mc":"写作","zcjstr":"缓考","zcj":0},
                {"kc_mc":"实验","zcj":0,"cjbs":"缓考"}
                """);
        sync().andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(240)))
                .andExpect(jsonPath("$.data[199].courseNo").value("200"))
                .andExpect(jsonPath("$.data[200].courseNo").value("201"))
                .andExpect(jsonPath("$.data[233].courseNo").value("00123"))
                .andExpect(jsonPath("$.data[233].examNature").value("正考"))
                .andExpect(jsonPath("$.data[234].examNature").value("补考"))
                .andExpect(jsonPath("$.data[235].flag").value("重修"))
                .andExpect(jsonPath("$.data[236].score").value("优秀"))
                .andExpect(jsonPath("$.data[237].score").value("及格"))
                .andExpect(jsonPath("$.data[238].score").value("缓考"))
                .andExpect(jsonPath("$.data[239].score").value("0"))
                .andExpect(jsonPath("$.data[239].flag").value("缓考"));
        assertEquals(List.of(1, 2), pages);
        verify(credentials).markSynced(1L, "demo");
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void timeoutOrEmptySecondPageNeverExposesTheFirst200Rows(boolean timeout) throws Exception {
        report240(timeout ? null : "");
        sync().andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.data").doesNotExist());
        assertEquals(List.of(1, 2), pages);
        verify(credentials, never()).markSynced(anyLong(), anyString());
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void onlyConfirmedZeroCanReplacePreviousGrades(boolean confirmed) throws Exception {
        String json = confirmed ? "{\"code\":0,\"count\":0,\"data\":[]}" : "{\"code\":0,\"data\":[]}";
        school.createContext("/jsxsd/kscj/", exchange ->
                reply(exchange, exchange.getRequestURI().getQuery() == null ? "" : json));
        var response = sync();
        if (confirmed) {
            response.andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data", hasSize(0)));
            verify(credentials).markSynced(1L, "demo");
        } else {
            response.andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.data").doesNotExist());
            verify(credentials, never()).markSynced(anyLong(), anyString());
        }
    }

    private static final String TERM_GRADES = """
            <table><tr><th>课程名称</th><th>成绩</th><th>考试性质</th><th>成绩标志</th></tr>
            <tr><td>英语</td><td>及格</td><td>正考</td><td></td></tr></table>
            """;

    private void byTerm(int secondStatus, String secondBody) {
        school.createContext("/jsxsd/kscj/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/cjcx_query")) {
                reply(exchange, """
                        <form id="kscjQueryForm" action="/jsxsd/kscj/cjcx_list">
                        <select name="kksj"><option value="2025-2026-1" selected>秋</option>
                        <option value="2025-2026-2">春</option></select></form>
                        """);
            } else if (path.endsWith("/cjcx_list") && "POST".equals(exchange.getRequestMethod())) {
                String form = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
                if (form.contains("kksj=2025-2026-1")) reply(exchange, TERM_GRADES);
                else if (form.contains("kksj=2025-2026-2")) reply(exchange, secondStatus, secondBody);
                else reply(exchange, "");
            } else {
                reply(exchange, "");
            }
        });
    }

    @Test void selectedDefaultIsNotAllTermsAndRepeatedCoursesKeepTheirOwnTerm() throws Exception {
        byTerm(200, TERM_GRADES);
        sync().andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].term").value("2025-2026-1"))
                .andExpect(jsonPath("$.data[1].term").value("2025-2026-2"));
        verify(credentials).markSynced(1L, "demo");
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "wrongTerm", "httpError"})
    void absentFailedOrMisdirectedTermNeverProducesAPartialSuccess(String failure) throws Exception {
        switch (failure) {
            case "missing" -> byTerm(200, "");
            case "wrongTerm" -> byTerm(200, TERM_GRADES.replace("<th>考试性质", "<th>学期")
                    .replace("<td>正考", "<td>2025-2026-1"));
            case "httpError" -> byTerm(503, TERM_GRADES);
        }
        sync().andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.data").doesNotExist());
        verify(credentials, never()).markSynced(anyLong(), anyString());
    }

    @Test void successfulEmptyResultIsReusedUntilTenMinutesAndRetainsItsOriginalTime() throws Exception {
        school.createContext("/jsxsd/kscj/", exchange -> {
            if (exchange.getRequestURI().getQuery() != null) {
                pages.add(1);
                reply(exchange, "{\"code\":0,\"count\":0,\"data\":[]}");
            } else {
                reply(exchange, "");
            }
        });
        sync().andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:00:00Z"));
        time.set(Instant.parse("2026-12-17T10:09:59Z"));
        sync().andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:00:00Z"));
        assertEquals(List.of(1), pages);

        time.set(Instant.parse("2026-12-17T10:10:00Z"));
        sync().andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:10:00Z"));
        assertEquals(List.of(1, 1), pages);
        verify(credentials, times(2)).markSynced(1L, "demo");
    }

    @Test void incompletePagesShareFailureUntilSixtySecondsWithoutPublishingDataOrTime() throws Exception {
        report240("");
        sync().andExpect(jsonPath("$.code").value(500));
        time.set(Instant.parse("2026-12-17T10:00:59Z"));
        sync().andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.refreshedAt").doesNotExist());
        assertEquals(List.of(1, 2), pages);

        time.set(Instant.parse("2026-12-17T10:01:00Z"));
        sync().andExpect(jsonPath("$.code").value(500));
        assertEquals(List.of(1, 2, 1, 2), pages);
        verify(credentials, never()).markSynced(anyLong(), anyString());
    }

    @Test void concurrentClientsShareAWholeTwoPageSchoolQuery() throws Exception {
        var upstreamStarted = new CountDownLatch(1);
        var releaseSchool = new CountDownLatch(1);
        school.createContext("/jsxsd/kscj/", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            if (query == null) {
                reply(exchange, "");
            } else if (query.contains("pageNum=1&")) {
                pages.add(1);
                upstreamStarted.countDown();
                try {
                    if (!releaseSchool.await(2, TimeUnit.SECONDS)) throw new IOException("school test deadline");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
                reply(exchange, page(rows(1, 200)));
            } else {
                pages.add(2);
                reply(exchange, page(rows(201, 240)));
            }
        });
        try (var clients = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = clients.submit(() -> sync());
            try {
                assertTrue(upstreamStarted.await(3, TimeUnit.SECONDS));
                var second = clients.submit(() -> sync());
                releaseSchool.countDown();
                for (var client : List.of(first, second)) {
                    client.get(5, TimeUnit.SECONDS)
                            .andExpect(jsonPath("$.data", hasSize(240)))
                            .andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:00:00Z"));
                }
            } finally {
                releaseSchool.countDown();
            }
        }
        assertEquals(List.of(1, 2), pages);
        verify(credentials).markSynced(1L, "demo");
    }

    @Test void accountPairsHaveSeparateResultsAndDisabledBindingCannotReuseAnExistingResult() throws Exception {
        report240(rows(201, 240));
        bind(1L, "alternate", 22L);
        bind(2L, "demo", 23L);
        sessions.cache(1L, "alternate", session);
        sessions.cache(2L, "demo", session);
        sync().andExpect(jsonPath("$.data", hasSize(240)));
        time.set(Instant.parse("2026-12-17T10:02:00Z"));
        sync(1L, "alternate").andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:02:00Z"));
        sync(2L, "demo").andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:02:00Z"));

        credentials.get(1L, "demo").setStatus(0);
        sync().andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.data").doesNotExist());
        assertEquals(List.of(1, 2, 1, 2, 1, 2), pages);
    }

    @Test void smsVerificationContinuesImmediatelyAndDoesNotPublishOrRecreateAnInvalidBinding() throws Exception {
        report240(rows(201, 240));
        var context = mock(PendingCas.class);
        var binding = credentials.get(1L, "demo");
        when(credentials.getDecryptedPassword(binding)).thenReturn("fixture");
        when(auth.login("demo", "fixture")).thenThrow(new MfaRequiredException(context, "***01"));
        when(auth.continueWithMfa(context, "000000")).thenReturn(session);
        sessions.invalidate(1L, "demo");

        String challenge = smsChallenge();
        confirmSms(challenge).andExpect(jsonPath("$.code").value(200));
        confirmSms(challenge).andExpect(jsonPath("$.code").value(410));
        sync().andExpect(jsonPath("$.data", hasSize(240)))
                .andExpect(jsonPath("$.refreshedAt").value("2026-12-17T10:00:00Z"));
        assertEquals(List.of(1, 2), pages);

        time.set(Instant.parse("2026-12-17T10:10:00Z"));
        sessions.invalidate(1L, "demo");
        String stale = smsChallenge();
        bind(1L, "demo", 24L);
        confirmSms(stale).andExpect(jsonPath("$.code").value(403));
        verify(auth).continueWithMfa(context, "000000");
        verify(credentials, never()).save(anyLong(), anyString(), anyString());
        assertEquals(List.of(1, 2), pages);
    }

    private String smsChallenge() throws Exception {
        try (var current = mockStatic(StpUtil.class)) {
            current.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
            String json = mvc.perform(get("/api/jw/grades").param("account", "demo"))
                    .andExpect(status().isPreconditionRequired())
                    .andExpect(jsonPath("$.data.needMfa").value(true))
                    .andReturn().getResponse().getContentAsString();
            return com.jayway.jsonpath.JsonPath.read(json, "$.data.challengeId");
        }
    }

    private ResultActions confirmSms(String challenge) throws Exception {
        try (var current = mockStatic(StpUtil.class)) {
            current.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
            return mvc.perform(post("/api/jw/bind/mfa")
                    .contentType("application/json")
                    .content("""
                             {"challengeId":"%s","code":"000000"}
                             """.formatted(challenge))).andExpect(status().isOk());
        }
    }
}
