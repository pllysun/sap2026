package com.sap.jw.controller;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.context.model.SaRequest;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.common.GlobalExceptionHandler;
import com.sap.config.ApiStatInterceptor;
import com.sap.config.RateLimitInterceptor;
import com.sap.config.WebMvcConfig;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.service.JwCredentialService;
import com.sap.jw.service.JwGradeShareService;
import com.sap.service.AppAccessService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class JwGradeShareHttpTest {
    private static final String MANAGE = "/api/jw/grade-shares";
    private static final String PUBLIC = "/api/jw/grade-share/";
    private static final String NAME = "成绩-2026-1.md";
    private static final String CONTENT = "# 模拟成绩\n唯一明细";

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private MockedStatic<SaHolder> saHolder;
    private JwCredentialService credentials;
    private final AtomicLong time = new AtomicLong(Instant.parse("2026-12-18T10:05:00Z").toEpochMilli());

    @BeforeEach
    void setup() throws Exception {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(WebConfig.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        credentials = context.getBean(JwCredentialService.class);
        var clock = mock(Clock.class);
        when(clock.millis()).thenAnswer(ignored -> time.get());
        ReflectionTestUtils.setField(context.getBean(JwGradeShareService.class), "clock", clock);
        bind(1L, "a");
        bind(1L, "b");
        bind(2L, "a");
        saHolder = managementRequest();
    }

    @AfterEach
    void stop() {
        saHolder.close();
        context.close();
    }

    @Test
    void anonymousPreviewOnlyShowsMetadataAndDownloadRechecksRevocation() throws Exception {
        var mapper = new ObjectMapper();
        String json;
        try (var loggedIn = login(1L)) {
            json = create("a").andExpect(jsonPath("$.code").value(200))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        }
        var data = mapper.readTree(json).get("data");
        String id = data.get("id").asText();
        String token = data.get("path").asText().split("#")[1];

        try (var anonymous = anonymous()) {
            mvc.perform(get(PUBLIC + "receive"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "private, no-store"))
                    .andExpect(header().string("Referrer-Policy", "no-referrer"))
                    .andExpect(header().doesNotExist("Content-Disposition"))
                    .andExpect(content().string(containsString("receive.js")))
                    .andExpect(content().string(not(containsString(CONTENT))));
            mvc.perform(get(PUBLIC + "receive.js"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("fetch('info'")));
            mvc.perform(form("info", token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.filename").value(NAME))
                    .andExpect(jsonPath("$.scope").value("2026-1"))
                    .andExpect(jsonPath("$.size").value(CONTENT.getBytes(StandardCharsets.UTF_8).length))
                    .andExpect(jsonPath("$.bytes").doesNotExist())
                    .andExpect(content().string(not(containsString(CONTENT))))
                    .andExpect(header().doesNotExist("Content-Disposition"));
            for (String ip : new String[] {"192.0.2.1", "198.51.100.2", "192.0.2.1"}) {
                mvc.perform(form("download", token).with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })).andExpect(status().isOk())
                        .andExpect(header().string("Content-Disposition", containsString("attachment")))
                        .andExpect(header().string("X-Accel-Buffering", "no"))
                        .andExpect(content().bytes(CONTENT.getBytes(StandardCharsets.UTF_8)));
            }
            create("a").andExpect(jsonPath("$.code").value(401));
            mvc.perform(delete(MANAGE + "/" + id).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(401));
        }

        try (var wrongUser = login(2L)) {
            mvc.perform(delete(MANAGE + "/" + id).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(404));
        }
        try (var owner = login(1L)) {
            mvc.perform(delete(MANAGE + "/" + id).param("account", "b"))
                    .andExpect(jsonPath("$.code").value(404));
            mvc.perform(delete(MANAGE + "/" + id).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(200));
        }
        mvc.perform(form("info", token)).andExpect(status().isGone());
        mvc.perform(form("download", token)).andExpect(status().isGone())
                .andExpect(content().string("链接已失效"));
    }

    @Test
    void downloadEndpointUsesCreationDeadlineAndServesTheOriginalSnapshot() throws Exception {
        long createdAt = time.get();
        byte[] original = CONTENT.getBytes(StandardCharsets.UTF_8);
        String token;
        try (var owner = login(1L)) {
            String json = create("a")
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.createdAt").value(createdAt))
                    .andExpect(jsonPath("$.data.expiresAt").value(createdAt + 600_000))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            token = new ObjectMapper().readTree(json).get("data").get("path").asText().split("#")[1];
            time.set(Instant.parse("2026-12-18T10:10:00Z").toEpochMilli());
            mvc.perform(upload("a", "# 新的成绩文件".getBytes(StandardCharsets.UTF_8)))
                    .andExpect(jsonPath("$.code").value(200));
        }

        try (var anonymous = anonymous()) {
            mvc.perform(form("download", token)).andExpect(status().isOk())
                    .andExpect(content().bytes(original));
            time.set(Instant.parse("2026-12-18T10:14:59Z").toEpochMilli());
            mvc.perform(form("download", token)).andExpect(status().isOk())
                    .andExpect(content().bytes(original));
            time.set(Instant.parse("2026-12-18T10:15:00Z").toEpochMilli());
            mvc.perform(form("download", token)).andExpect(status().isGone())
                    .andExpect(content().string("链接已失效"));
        }
    }

    @Test
    void unboundDisabledOrRevokedAccountsCannotCreateAndOversizedFilesAreRejected() throws Exception {
        var disabled = new JwCredential();
        disabled.setJwAccount("disabled");
        disabled.setStatus(0);
        when(credentials.get(1L, "disabled")).thenReturn(disabled);
        var revoked = bind(1L, "b");
        when(credentials.get(1L, "revoked")).thenReturn(revoked, (JwCredential) null);
        try (var owner = login(1L)) {
            create("unknown").andExpect(jsonPath("$.code").value(403));
            create("disabled").andExpect(jsonPath("$.code").value(403));
            create("revoked").andExpect(jsonPath("$.code").value(403));
            mvc.perform(upload("a", new byte[JwGradeShareService.MAX_FILE_BYTES + 1]))
                    .andExpect(jsonPath("$.code").value(413));
            mvc.perform(upload("a", new byte[0])).andExpect(jsonPath("$.code").value(400));
            doThrow(new com.sap.common.BusinessException(403, "权限失效"))
                    .when(context.getBean(AppAccessService.class)).requireFullAccess(1L);
            create("a").andExpect(jsonPath("$.code").value(403));
        }
    }

    @Test
    void managementListsOnlyActiveLinksAndDeletesOnlyTheSelectedLink() throws Exception {
        byte[] firstBytes = {1};
        byte[] secondBytes = {2};
        byte[] thirdBytes = {3};
        JsonNode first;
        JsonNode second;
        JsonNode third;
        try (var owner = login(1L)) {
            first = created("a", "md", "2026-1", firstBytes);
            time.addAndGet(1_000);
            second = created("a", "xlsx", "2026-2", secondBytes);
            time.addAndGet(1_000);
            third = created("a", "pdf", "全部学期", thirdBytes);
            create("a").andExpect(jsonPath("$.code").value(409));
            created("b", "md", "2026-1", new byte[] {4});
            list("b").andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].id").value(not(id(first))));
            list("unbound").andExpect(jsonPath("$.code").value(403));
        }

        try (var anotherAppUser = login(2L)) {
            list("a").andExpect(jsonPath("$.data.length()").value(0));
            mvc.perform(delete(MANAGE + "/" + id(second)).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(404));
        }
        try (var anonymous = anonymous()) {
            list("a").andExpect(jsonPath("$.code").value(401));
            mvc.perform(delete(MANAGE + "/" + id(second)).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(401));
            for (JsonNode link : List.of(first, second, third)) {
                mvc.perform(form("info", token(link))).andExpect(status().isOk());
            }
        }

        time.addAndGet(1_000);
        try (var secondDevice = login(1L)) {
            list("a")
                    .andExpect(header().string("Cache-Control", "private, no-store"))
                    .andExpect(jsonPath("$.data.length()").value(3))
                    .andExpect(jsonPath("$.data[0].id").value(id(third)))
                    .andExpect(jsonPath("$.data[1].id").value(id(second)))
                    .andExpect(jsonPath("$.data[1].format").value("xlsx"))
                    .andExpect(jsonPath("$.data[1].scope").value("2026-2"))
                    .andExpect(jsonPath("$.data[1].path").value(second.get("path").asText()))
                    .andExpect(jsonPath("$.data[1].createdAt").value(second.get("createdAt").asLong()))
                    .andExpect(jsonPath("$.data[1].expiresAt").value(second.get("expiresAt").asLong()))
                    .andExpect(jsonPath("$.data[1].bytes").doesNotExist())
                    .andExpect(jsonPath("$.data[2].id").value(id(first)));
            mvc.perform(delete(MANAGE + "/" + id(second)).param("account", "b"))
                    .andExpect(jsonPath("$.code").value(404));
            mvc.perform(delete(MANAGE + "/" + id(second)).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(200));
            list("a").andExpect(jsonPath("$.data.length()").value(2))
                    .andExpect(jsonPath("$.data[0].id").value(id(third)))
                    .andExpect(jsonPath("$.data[0].expiresAt").value(third.get("expiresAt").asLong()))
                    .andExpect(jsonPath("$.data[1].id").value(id(first)))
                    .andExpect(jsonPath("$.data[1].expiresAt").value(first.get("expiresAt").asLong()));
        }

        mvc.perform(form("download", token(second))).andExpect(status().isGone());
        mvc.perform(form("download", token(first))).andExpect(status().isOk()).andExpect(content().bytes(firstBytes));
        mvc.perform(form("download", token(third))).andExpect(status().isOk()).andExpect(content().bytes(thirdBytes));

        try (var owner = login(1L)) {
            created("a", "md", "2026-2", new byte[] {5});
            list("a").andExpect(jsonPath("$.data.length()").value(3));
            time.set(first.get("expiresAt").asLong());
            list("a").andExpect(jsonPath("$.data.length()").value(2));
            created("a", "md", "2026-1", new byte[] {6});
            list("a").andExpect(jsonPath("$.data.length()").value(3));
        }
        mvc.perform(form("download", token(first))).andExpect(status().isGone());
    }

    @Test
    void simultaneousRefillViaManagementApiLeavesThreeLinks() throws Exception {
        JsonNode first;
        JsonNode second;
        try (var owner = login(1L)) {
            first = created("a", "md", "2026-1", new byte[] {1});
            second = created("a", "pdf", "全部学期", new byte[] {2});
            JsonNode removed = created("a", "xlsx", "2026-2", new byte[] {3});
            mvc.perform(delete(MANAGE + "/" + id(removed)).param("account", "a"))
                    .andExpect(jsonPath("$.code").value(200));
        }

        var barrier = new CyclicBarrier(2);
        try (var clients = Executors.newFixedThreadPool(2)) {
            var firstDevice = clients.submit(() -> refillFromDevice("192.0.2.1", barrier));
            var secondDevice = clients.submit(() -> refillFromDevice("198.51.100.1", barrier));
            assertEquals(List.of(200, 409), List.of(firstDevice.get(10, TimeUnit.SECONDS),
                    secondDevice.get(10, TimeUnit.SECONDS)).stream().sorted().toList());
        }
        try (var owner = login(1L)) {
            list("a").andExpect(jsonPath("$.data.length()").value(3));
        }
        mvc.perform(form("download", token(first))).andExpect(status().isOk()).andExpect(content().bytes(new byte[] {1}));
        mvc.perform(form("download", token(second))).andExpect(status().isOk()).andExpect(content().bytes(new byte[] {2}));
    }

    private int refillFromDevice(String ip, CyclicBarrier barrier) throws Exception {
        try (var owner = login(1L); var request = managementRequest()) {
            barrier.await(5, TimeUnit.SECONDS);
            var result = mvc.perform(upload("a", new byte[] {4}).with(http -> {
                http.setRemoteAddr(ip);
                return http;
            })).andReturn();
            return new ObjectMapper().readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .get("code").asInt();
        }
    }

    private JsonNode created(String account, String format, String scope, byte[] contents) throws Exception {
        var result = mvc.perform(post(MANAGE).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .queryParam("account", account)
                .queryParam("filename", "成绩-" + scope + "." + format)
                .queryParam("format", format)
                .queryParam("scope", scope)
                .content(contents))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return new ObjectMapper().readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }

    private static String id(JsonNode link) {
        return link.get("id").asText();
    }

    private static String token(JsonNode link) {
        return link.get("path").asText().split("#", 2)[1];
    }

    private ResultActions list(String account) throws Exception {
        return mvc.perform(get(MANAGE).queryParam("account", account));
    }

    private static MockedStatic<SaHolder> managementRequest() {
        var holder = mockStatic(SaHolder.class);
        var request = mock(SaRequest.class);
        when(request.getRequestPath()).thenReturn(MANAGE);
        holder.when(SaHolder::getRequest).thenReturn(request);
        return holder;
    }

    private ResultActions create(String account) throws Exception {
        return mvc.perform(upload(account, CONTENT.getBytes(StandardCharsets.UTF_8)));
    }

    private static MockHttpServletRequestBuilder upload(String account, byte[] payload) {
        return post(MANAGE).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .queryParam("account", account)
                .queryParam("filename", NAME)
                .queryParam("format", "md")
                .queryParam("scope", "2026-1")
                .content(payload);
    }

    private static MockHttpServletRequestBuilder form(String action, String token) {
        return post(PUBLIC + action).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("token=" + token);
    }

    private JwCredential bind(long user, String account) {
        var binding = new JwCredential();
        binding.setJwAccount(account);
        binding.setStatus(1);
        when(credentials.get(user, account)).thenReturn(binding);
        return binding;
    }

    private MockedStatic<StpUtil> login(long user) {
        var session = mockStatic(StpUtil.class);
        session.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        return session;
    }

    private MockedStatic<StpUtil> anonymous() {
        var session = mockStatic(StpUtil.class);
        session.when(StpUtil::checkLogin).thenThrow(NotLoginException.newInstance(
                "login", NotLoginException.NOT_TOKEN, "未登录", null));
        return session;
    }

    @Configuration
    @EnableWebMvc
    @Import({JwGradeShareController.class, GlobalExceptionHandler.class})
    static class WebConfig {
        @Bean JwGradeShareService shares() { return new JwGradeShareService(); }
        @Bean JwCredentialService credentials() { return mock(JwCredentialService.class); }
        @Bean AppAccessService access() { return mock(AppAccessService.class); }
        @Bean WebMvcConfigurer productionInterceptors() throws Exception {
            var statistics = mock(ApiStatInterceptor.class);
            when(statistics.preHandle(any(), any(), any())).thenReturn(true);
            var limiter = mock(RateLimitInterceptor.class);
            when(limiter.preHandle(any(), any(), any())).thenReturn(true);

            var config = new WebMvcConfig();
            ReflectionTestUtils.setField(config, "apiStatInterceptor", statistics);
            ReflectionTestUtils.setField(config, "rateLimitInterceptor", limiter);
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    config.addInterceptors(registry);
                }
            };
        }
    }
}
