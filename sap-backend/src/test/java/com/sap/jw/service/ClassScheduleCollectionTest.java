package com.sap.jw.service;

import com.alibaba.fastjson2.JSON;
import com.sap.common.BusinessException;
import com.sap.entity.User;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.client.MfaRequiredException;
import com.sap.jw.client.PendingCas;
import com.sap.jw.entity.JwCredential;
import com.sap.mapper.UserMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 只用本地页面/分页样本。数据库走正式的建表、迁移和四表事务代码。 */
class ClassScheduleCollectionTest {
    private static final String TERM = "2026-2027-1";
    private static final String HTML = """
            <select name="xnxq01id">
                <option value="">选择学期</option>
                <option value="2026-2027-1" selected>秋季</option>
                <option value="2026-2027-1">重复</option>
            </select>
            <select name="view"><option value="class">班级</option></select>
            <input name="type" value="show" type="checkbox" checked>
            <input name="skip" value="skip" type="radio">
            <input name="button" type="button">
            """;
    private final JwSessionManager sessions = mock(JwSessionManager.class);
    private final JwCredentialService credentials = mock(JwCredentialService.class);
    private final JwHttpSession http = mock(JwHttpSession.class);
    private final UserMapper users = mock(UserMapper.class);
    private final JwCalendarService calendar = mock(JwCalendarService.class);
    private final String batch = UUID.randomUUID().toString();
    private JdbcTemplate jdbc;
    private ClassScheduleService service;
    private String badSource;
    private String page = HTML;

    @BeforeEach
    void setup() throws Exception {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        service = new ClassScheduleService(jdbc, sessions, credentials, users, calendar, new DataSourceTransactionManager(ds));
        service.ensureSchema();
        var actor = new User();
        actor.setName("管理甲");
        actor.setStudentId("S10");
        when(users.selectById(10L)).thenReturn(actor);
        when(credentials.defaultAccount(10L)).thenReturn("demo");
        when(sessions.getSession(10L, "demo")).thenReturn(http);
        when(sessions.loginEphemeral("demo", "fixture")).thenReturn(http);
        when(calendar.storedDates()).thenReturn(Map.of(TERM, "2026-09-07"));
        when(calendar.getSemesterStart((JwHttpSession) null, TERM)).thenReturn("2026-09-07");
        when(http.getJwglBase()).thenReturn("https://school.test");
        when(http.getFollow(anyString(), eq(6))).thenAnswer(call -> response(page));
        when(http.getFollow(anyString(), eq(4), anyMap())).thenAnswer(call -> {
            String url = call.getArgument(0);
            assertTrue(url.contains("type=show") && url.contains("view=class"));
            assertFalse(url.contains("skip") || url.contains("button"));
            if (badSource != null && url.contains(badSource)) return response("{}");
            Map<String, String> row = new HashMap<>(Map.of("jx0404id", "J1", "kch", "C-01", "zzdweek", "星期三",
                    "jc", "3-4", "kkzc", "1-16", "ksnd", "2026", "dwmc", "信息学院", "zymc", "计算机", "bj", "一班"));
            if (url.contains("kbxx_teacher")) row.put("xm", "张老师");
            if (url.contains("kbxx_kc")) row.put("kcmc", "算法设计");
            if (url.contains("kbxx_classroom")) row.put("jsmc", "A101");
            if (url.contains("kbxx_xzb")) {
                row.put("zxs", "暂无"); row.put("zhxs", "32"); row.put("xf", "2.5");
            }
            return response(JSON.toJSONString(Map.of("code", 0, "count", 1, "data", List.of(row))));
        });
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<byte[]> response(String body) {
        // 样本无需真实网络请求间隔。
        ReflectionTestUtils.setField(service, "lastRequestAt", 0L);
        HttpResponse<byte[]> result = mock(HttpResponse.class);
        when(result.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        return result;
    }

    @AfterEach
    void cleanup() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    @SuppressWarnings("unchecked")
    void fullImportCombinesAllFourSourcesAndPreservesCalendarAndAudit() {
        var result = service.pull(10L, null, null, "MANUAL", null);
        assertEquals(1, result.get("terms"));
        assertEquals(Map.of("class", 1, "teacher", 1, "course", 1, "room", 1), result.get("counts"));
        assertEquals("SUCCESS", service.progress((String) result.get("batchId")).get("status"));
        var latest = service.logs(1).getFirst();
        assertEquals("管理甲", latest.get("actorName"));
        assertEquals(4, latest.get("rowCount"));
        assertEquals(1, service.terms().size());
        assertEquals("秋季", service.terms().getFirst().get("label"));
        assertEquals("2026-09-07", service.terms().getFirst().get("semesterStartDate"));
        assertEquals(1, service.classes(TERM, null, null).size());
        assertTrue(service.classes(TERM, "信息学院", "计算机", "2025").isEmpty());
        assertEquals("一班", service.classes(TERM, "信息学院 ", " 计算机", "2026").getFirst().get("className"));
        var schedule = service.schedule(TERM, "信息学院", "计算机", "一班");
        assertEquals(1, ((List<?>) schedule.get("terms")).size());
        var courses = (List<Map<String, Object>>) schedule.get("courses");
        assertEquals(1, courses.size());
        assertEquals(Map.of("name", "算法设计", "teacher", "张老师", "room", "A101", "dayName", "星期三", "day", 3,
                "weeks", "1-16", "section", "3-4", "sectionIndex", 2, "nodes", List.of(3, 4), "type", ""), courses.getFirst());
        assertEquals(32, jdbc.queryForObject("SELECT hours FROM jw_class_schedule_class", Integer.class));
        assertEquals(2.5, jdbc.queryForObject("SELECT credit FROM jw_class_schedule_class", Double.class));
        assertEquals(List.of(), service.scheduleForSync(TERM, "信息学院", "计算机", "2026", "一班").get("terms"));

        // 同学期采集会替换快照、更新统计，不能重复插入课程或学期。
        service.pullWithSession(10L, "demo", TERM, "MANUAL", "操作员", batch, http);
        assertEquals(1, service.terms().size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_class", Integer.class));
        assertEquals("SUCCESS", service.progress(batch).get("status"));
    }

    @Test
    void incompleteSourceAndDatabaseFailureBothPreserveOldSnapshot() {
        jdbc.update("INSERT INTO jw_class_schedule_class(term_value,source_key,course_name) VALUES(?,?,?)", TERM, "old", "旧课");
        badSource = "kbxx_classroom";
        assertThrows(IllegalStateException.class, () -> service.pullAs(10L, "demo", TERM, "MANUAL", 10L, null, batch));
        assertEquals("FAILED", service.progress(batch).get("status"));
        assertEquals("旧课", jdbc.queryForObject("SELECT course_name FROM jw_class_schedule_class", String.class));

        jdbc.execute("ALTER TABLE jw_class_schedule_room ADD CONSTRAINT missing_room CHECK(room_name <> 'A101')");
        badSource = null;
        assertThrows(DataAccessException.class, () -> service.pullWithCredentials(10L, " demo ", "fixture", TERM, null, "甲"));
        assertEquals("旧课", jdbc.queryForObject("SELECT course_name FROM jw_class_schedule_class", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_teacher", Integer.class));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_pull_log WHERE message LIKE '%事务已回滚%'", Integer.class));
    }

    @Test
    void scheduledPullAndUnavailableTermsAreAudited() {
        when(credentials.decryptEncryptedPassword("")).thenReturn("fixture");
        page = HTML.replace("xnxq01id", "other");
        assertThrows(BusinessException.class, () -> service.pullScheduled(10L, "demo", null, 10L, null));
        assertEquals("AUTO", service.logs(1).getFirst().get("triggerType"));
        assertEquals("FAILED", service.logs(1).getFirst().get("status"));
        assertEquals(1, service.pullScheduled(10L, "demo", TERM, null, null).get("terms"));
        assertEquals(TERM, service.terms().getFirst().get("label"));
        verify(sessions, times(2)).loginEphemeral("demo", "fixture");
    }

    @Test
    void invalidInputsAndInterruptedCollectionLeaveTheNextBatchRunnable() throws Exception {
        assertThrows(BusinessException.class, () -> service.pullWithCredentials(10L, null, "fixture", null, null, null));
        assertThrows(BusinessException.class, () -> service.pullWithCredentials(10L, "demo", " ", null, null, null));
        assertThrows(BusinessException.class, () -> service.pullWithSession(10L, "demo", null, null, null, batch, null));
        assertThrows(BusinessException.class, () -> service.pullAs(22L, null, TERM, null, 10L, null));
        assertEquals("管理甲", service.logs(1).getFirst().get("actorName"));
        when(sessions.getSession(10L, "demo")).thenThrow(new MfaRequiredException(mock(PendingCas.class), "masked"));
        assertThrows(MfaRequiredException.class, () -> service.pullAs(10L, "demo", TERM, null, 10L, null, batch));
        assertEquals("PENDING", service.progress(batch).get("status"));
        doThrow(new IOException("offline")).when(http).getFollow(anyString(), eq(6));
        assertThrows(BusinessException.class, () -> service.pullWithSession(10L, "demo", TERM, null, null, batch, http));
        assertEquals("FAILED", service.progress(batch).get("status"));
    }

    @Test
    void configuredScheduleCanBeChangedAndAuditedWithoutExposingPassword() {
        var config = service.scheduleConfig();
        assertEquals("DAILY", config.get("scheduleType"));
        when(credentials.encryptPassword("fixture")).thenReturn("ciphertext");
        service.updateScheduleConfig(Map.of("enabled", 1, "scheduleType", "weekly", "dayOfWeek", 2,
                "hour", 12, "minute", 35, "jwAccount", "demo", "ownerUserId", 10L, "jwPassword", "fixture"), 1L);
        config = service.scheduleConfig();
        assertEquals("WEEKLY", config.get("scheduleType"));
        assertEquals(12, ((Number) config.get("hour")).intValue());
        assertEquals(35, ((Number) config.get("minute")).intValue());
        assertEquals(1, config.get("hasJwPassword"));
        assertFalse(config.containsValue("ciphertext"));
        jdbc.update("UPDATE jw_class_schedule_pull_schedule SET last_run_key='old'");
        service.updateScheduleConfig(Map.of("enabled", "true", "scheduleType", "MONTHLY", "dayOfMonth", 31,
                "ownerUserId", 10L), 2L);
        assertEquals(1, service.scheduleConfig().get("hasJwPassword"));
        when(credentials.get(11L, "other")).thenReturn(new JwCredential());
        service.updateScheduleConfig(Map.of("enabled", true, "scheduleType", "ONCE", "runAt", "2027-01-01 09:00:00",
                "ownerUserId", 11L, "jwAccount", "other"), 3L);
        config = service.scheduleConfig();
        assertEquals(0, config.get("hasJwPassword"));
        assertNotNull(config.get("runAt"));
        assertNull(config.get("lastRunKey"));
        assertEquals(1L, config.get("createdBy"));
        assertEquals(3L, config.get("updatedBy"));
        assertEquals(11L, config.get("ownerUserId"));
    }

    @Test
    void invalidSchedulesDoNotMutateExistingConfiguration() {
        when(credentials.get(10L, "demo")).thenReturn(new JwCredential());
        for (var input : List.<Map<String, Object>>of(
                Map.of("scheduleType", "sometimes"), Map.of("hour", 24), Map.of("minute", -1),
                Map.of("runAt", "invalid"), Map.of("enabled", "1"), Map.of("enabled", true, "ownerUserId", 11L),
                Map.of("enabled", true, "ownerUserId", 10L, "jwAccount", "other"),
                Map.of("scheduleType", "WEEKLY", "dayOfWeek", 8),
                Map.of("scheduleType", "MONTHLY", "dayOfMonth", 0),
                Map.of("enabled", true, "scheduleType", "ONCE", "ownerUserId", 10L))) {
            BusinessException failure = assertThrows(BusinessException.class, () -> service.updateScheduleConfig(input, 10L));
            assertEquals(400, failure.getCode());
        }
        assertEquals("DAILY", service.scheduleConfig().get("scheduleType"));
        assertNull(service.scheduleConfig().get("updatedBy"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void migrationWidensLegacyClassAndAllWeekdaysAreMapped() {
        jdbc.execute("ALTER TABLE jw_class_schedule_class ALTER COLUMN class_name VARCHAR(255)");
        service.ensureSchema();
        String name = "班".repeat(300);
        for (String day : List.of("一", "二", "三", "四", "五", "六", "日", "")) {
            jdbc.update("""
                    INSERT INTO jw_class_schedule_class(term_value, source_key, weekday, class_name, college, major)
                    VALUES(?, ?, ?, ?, 'C', 'M')
                    """, TERM, day, day, name);
        }
        var rows = (List<Map<String, Object>>) service.schedule(TERM, "C", "M", name).get("courses");
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 0), rows.stream().map(r -> r.get("day")).toList());
        assertTrue(rows.stream().allMatch(r -> r.get("sectionIndex").equals(1)));
    }

    @Test
    void emptySourcesReplacePriorRowsAndCalendarFailureDoesNotBlockAValidCollection() throws Exception {
        jdbc.update("INSERT INTO jw_class_schedule_class(term_value,source_key) VALUES(?,?)", TERM, "old");
        doAnswer(call -> response("{\"code\":0,\"count\":0,\"data\":[]}"))
                .when(http).getFollow(anyString(), eq(4), anyMap());
        when(calendar.getSemesterStart(http, TERM)).thenThrow(new IllegalStateException("calendar offline"));
        service.queuePull(batch, TERM, 10L);
        assertEquals("管理甲", service.logs(1).getFirst().get("actorName"));
        assertEquals(batch, service.pullAs(10L, null, TERM, "MANUAL", 10L, null, batch).get("batchId"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_class", Integer.class));
        assertEquals(1, service.pullWithCredentials(10L, "demo", "fixture", TERM, "MANUAL", null).get("terms"));
        assertEquals(0, service.terms().getFirst().get("rowCount"));
        service.recordTaskState("not-present", "FAILED", "ignored");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_pull_log WHERE batch_id='not-present'", Integer.class));
    }

    @Test
    void missingConfigStartsWithDefaultsAndSchemaInitializationIsRepeatable() {
        jdbc.execute("DELETE FROM jw_class_schedule_pull_schedule");
        assertEquals(Map.of("id", 1, "enabled", false, "scheduleType", "DAILY", "hour", 0, "minute", 0), service.scheduleConfig());
        service.ensureSchema();
        service.ensureSchema();
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM jw_class_schedule_pull_schedule", Integer.class));
        service.updateScheduleConfig(Map.of("enabled", false, "clearJwPassword", true), 3L);
        assertEquals(0, service.scheduleConfig().get("hasJwPassword"));
    }
}
