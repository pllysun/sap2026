package com.sap.service.mysql;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.common.GlobalExceptionHandler;
import com.sap.controller.StudyController;
import com.sap.entity.StudyScore;
import com.sap.service.StudyService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.function.ThrowingSupplier;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.stream.LongStream;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class StudyMySqlIT {
    private final LocalMySql mysql = new LocalMySql();
    private JdbcTemplate db;
    private ConfigurableApplicationContext backend;
    private MockMvc mvc;
    private StudyService study;

    @BeforeAll
    void upgrade(@TempDir Path dir) throws Exception {
        var source = mysql.start(dir);
        db = new JdbcTemplate(source);
        load("legacy.sql");
        assertEquals(0, linkColumns());
        try (var firstBoot = StudyBackend.start(source)) {
            assertEquals(1, linkColumns());
            db.update("""
                    INSERT INTO sys_user(id,student_id,name,password,qq) VALUES
                    (10,'S10','甲','disabled','10'), (11,'S11','乙','disabled','11'),
                    (12,'S12','丙','disabled','12'), (90,'L90','负责人甲','disabled','90'),
                    (91,'L91','负责人乙','disabled','91')
                    """);
        }
        backend = StudyBackend.start(source);
        study = backend.getBean(StudyService.class);
        mvc = MockMvcBuilders.standaloneSetup(backend.getBean(StudyController.class))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private void load(String script) {
        var data = new ResourceDatabasePopulator(new ClassPathResource("study/" + script));
        data.setSqlScriptEncoding("UTF-8");
        data.execute(db.getDataSource());
    }

    private int linkColumns() {
        return db.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE()
                  AND table_name='study_material' AND column_name='oj_set_id'
                """, Integer.class);
    }

    @AfterAll
    void stop() throws Exception {
        try (mysql) {
            if (backend != null) backend.close();
        }
    }

    @AfterEach
    void removeExtraActivities() {
        for (String table : List.of("study_score", "study_material", "study_member", "study_leader")) {
            db.update("DELETE FROM " + table + " WHERE activity_id<>1");
        }
        db.update("DELETE FROM study_activity WHERE id<>1");
    }

    private ResultActions as(long user, MockHttpServletRequestBuilder request) throws Exception {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(user);
            login.when(StpUtil::getLoginId).thenReturn(user);
            login.when(() -> StpUtil.hasRole("2")).thenReturn(user == 99);
            return mvc.perform(request).andExpect(status().isOk());
        }
    }

    @Test
    void upgradeKeepsLegacyHomeworkAndScore() throws Exception {
        assertEquals(1, linkColumns());
        assertNull(db.queryForObject("SELECT oj_set_id FROM study_material WHERE file_type=1", Long.class));
        as(10, get("/api/study/my-status"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.ojProgress").isEmpty())
                .andExpect(jsonPath("$.data.homework.fileName").value("旧作业.pdf"))
                .andExpect(jsonPath("$.data.homework.fileUrl").value("https://files.example.test/task.pdf"))
                .andExpect(jsonPath("$.data.submissions[0].fileName").value("解答.pdf"))
                .andExpect(jsonPath("$.data.weekScore.score").value(4))
                .andExpect(jsonPath("$.data.weekScore.comment").value("历史评语"));
    }

    private void secondActivity() {
        db.update("INSERT INTO study_activity(id,grade,seq_num,current_week,active_week) VALUES(2,'2025',2,2,2)");
        db.update("""
                INSERT INTO study_leader(id,activity_id,user_id,student_id)
                VALUES (3,2,90,'L90'),(4,2,91,'L91')
                """);
        db.update("""
                INSERT INTO study_member(activity_id,week,user_id,leader_id)
                VALUES (2,2,10,3),(2,2,11,4),(2,2,12,3),(2,1,10,3),(2,1,11,3)
                """);
    }

    @Test
    void newHomeworkCountsOnlyValidAttemptsWithinEachLeadersRoster() throws Exception {
        secondActivity();
        load("attempts.sql");
        as(99, post("/api/study/homework/upload").contentType("application/json")
                .content("""
                        {"activityId":2,"week":2,"ojSetId":7}
                        """)).andExpect(jsonPath("$.code").value(200));
        as(99, get("/api/study/homework/schedule?activityId=2"))
                .andExpect(jsonPath("$.data[0].ojSetId").value(7))
                .andExpect(jsonPath("$.data[0].fileUrl").value(""));
        as(10, get("/api/study/my-status"))
                .andExpect(jsonPath("$.data.ojProgress.setName").value("数组入门"))
                .andExpect(jsonPath("$.data.ojProgress.solved").value(1))
                .andExpect(jsonPath("$.data.ojProgress.total").value(2))
                .andExpect(jsonPath("$.data.ojProgress.submissions").value(5))
                .andExpect(jsonPath("$.data.ojProgress.errors").value(equalTo(Map.of("WA", 2, "CE", 1))));

        String progress = "/api/study/homework/oj-progress?activityId=2&week=2";
        measure("leader progress", 5, () -> as(90, get(progress)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.members[*].userId").value(contains(10, 12)))
                .andExpect(jsonPath("$.data.members[0].solved").value(1))
                .andExpect(jsonPath("$.data.members[0].submissions").value(5))
                .andExpect(jsonPath("$.data.members[0].errors").value(equalTo(Map.of("WA", 2, "CE", 1))))
                .andExpect(jsonPath("$.data.members[1].submissions").value(0))
                .andExpect(jsonPath("$.data.members[1].errors").value(equalTo(Map.of())));
        as(91, get(progress)).andExpect(jsonPath("$.data.members[*].userId").value(contains(11)))
                .andExpect(jsonPath("$.data.members[0].errors").value(equalTo(Map.of("RE", 1))));
        as(99, get(progress)).andExpect(jsonPath("$.data.members[*].userId").value(contains(10, 11, 12)));
        as(10, get(progress)).andExpect(jsonPath("$.code").value(403));

        as(90, post("/api/study/score").contentType("application/json").content("""
                {"activityId":2,"week":2,"memberUserId":10,"score":8,"comment":"人工评语保留，注意检查边界"}
                """)).andExpect(jsonPath("$.code").value(200));
        assertEquals(1, db.update("UPDATE oj_submission SET status='AC' WHERE accepted_at=3"));
        as(10, get("/api/study/my-status"))
                .andExpect(jsonPath("$.data.ojProgress.solved").value(2))
                .andExpect(jsonPath("$.data.ojProgress.errors").value(equalTo(Map.of("WA", 1, "CE", 1))))
                .andExpect(jsonPath("$.data.weekScore.score").value(8))
                .andExpect(jsonPath("$.data.weekScore.comment").value("人工评语保留，注意检查边界"));
        as(99, get("/api/study/homework/schedule?activityId=1"))
                .andExpect(jsonPath("$.data[0].fileName").value("旧作业.pdf"))
                .andExpect(jsonPath("$.data[0].ojSetId").doesNotExist());
    }

    @Test
    void tiedTotalsHaveStablePagesAndMatchingPersonalRanks() throws Exception {
        secondActivity();
        db.update("""
                INSERT INTO study_score(activity_id,week,member_user_id,leader_user_id,score,comment) VALUES
                (2,2,11,91,10,'乙'),(2,2,12,90,8,'丙'),(2,1,10,90,4,'甲一'),(2,2,10,90,6,'甲二')
                """);
        record Page(int page, int user, int total, int rank) {}
        for (Page row : List.of(new Page(1, 10, 10, 1), new Page(2, 11, 10, 1), new Page(3, 12, 8, 3))) {
            measure("personal scores " + row.user(), 5, () -> as(row.user(), get("/api/study/my-scores")))
                    .andExpect(jsonPath("$.data.activities[0].activityId").value(2))
                    .andExpect(jsonPath("$.data.activities[0].totalParticipants").value(3))
                    .andExpect(jsonPath("$.data.activities[0].totalScore").value(row.total()))
                    .andExpect(jsonPath("$.data.activities[0].rank").value(row.rank()));
            as(row.user(), get("/api/study/ranking?activityId=2&size=1&current={page}", row.page()))
                    .andExpect(jsonPath("$.data.total").value(3))
                    .andExpect(jsonPath("$.data.records.length()").value(1))
                    .andExpect(jsonPath("$.data.records[0].userId").value(row.user()))
                    .andExpect(jsonPath("$.data.records[0].totalScore").value(row.total()))
                    .andExpect(jsonPath("$.data.records[0].rank").value(row.rank()));
        }
        measure("ranking", 1, () -> as(10, get("/api/study/ranking?activityId=2&size=3")))
                .andExpect(jsonPath("$.data.records[*].userId").value(contains(10, 11, 12)));
    }

    @Test
    void gradingBlocksDeletionAndPreservesTheSubmittedFile() throws Exception {
        prepareOriginalSubmission();
        gradeWhileStudentWaits(2, () -> study.deleteMySubmission(2L, 2, 10L));
        assertEquals(List.of("original.pdf"), submittedFiles());
    }

    @Test
    void gradingBlocksLateSubmissionWithoutLeavingAFile() throws Exception {
        secondActivity();
        attachment(1);
        gradeWhileStudentWaits(1, () -> study.lateSubmitStudentHomework(
                2L, 1, 10L, null, "https://files.example.test/late", "late.pdf"));
        assertTrue(submittedFiles().isEmpty());
    }

    private void attachment(int week) {
        db.update("""
                INSERT INTO study_material(activity_id,week,user_id,file_type,file_name,file_url)
                VALUES (2,?,90,1,'task.pdf','https://files.example.test/task')
                """, week);
    }

    private List<String> submittedFiles() {
        return db.queryForList("SELECT file_name FROM study_material WHERE activity_id=2 AND file_type=2", String.class);
    }

    private void gradeWhileStudentWaits(int week, Runnable studentAction) throws Exception {
        var score = new StudyScore();
        score.setActivityId(2L);
        score.setWeek(week);
        score.setLeaderUserId(90L);
        score.setMemberUserId(10L);
        score.setExpectedSubmissionId(db.queryForObject("""
                SELECT MAX(id) FROM study_material
                WHERE activity_id=2 AND week=? AND user_id=10 AND file_type=2
                """, Long.class, week));
        score.setScore(8);
        score.setComment("思路清晰，注意检查边界条件");
        var tx = new TransactionTemplate(backend.getBean(PlatformTransactionManager.class));
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> student = tx.execute(status -> {
                study.score(score);
                Long grader = db.queryForObject("SELECT CONNECTION_ID()", Long.class);
                var pending = executor.submit(studentAction);
                // 看到第二条连接确实被评分事务阻塞才允许提交，避免把线程未调度误判为锁等待。
                await().atMost(8, TimeUnit.SECONDS).until(() -> db.queryForObject("""
                        SELECT COUNT(*) FROM performance_schema.data_lock_waits w
                        JOIN performance_schema.threads b ON b.thread_id=w.blocking_thread_id
                        JOIN performance_schema.threads r ON r.thread_id=w.requesting_thread_id
                        JOIN performance_schema.data_locks l ON l.engine_lock_id=w.requesting_engine_lock_id
                        WHERE b.processlist_id=? AND r.processlist_id<>b.processlist_id
                          AND l.object_schema=DATABASE() AND l.object_name='study_activity'
                        """, Integer.class, grader) > 0);
                return pending;
            });
            var failure = assertThrows(ExecutionException.class, () -> student.get(8, TimeUnit.SECONDS));
            var cause = assertInstanceOf(BusinessException.class, failure.getCause());
            assertTrue(cause.getMessage().contains("已评分"));
        }
        assertEquals(8, db.queryForObject("""
                SELECT score FROM study_score WHERE activity_id=2 AND week=? AND member_user_id=10
                  AND leader_user_id=90 AND comment='思路清晰，注意检查边界条件'
                """, Integer.class, week));
    }

    private void prepareOriginalSubmission() {
        secondActivity();
        attachment(2);
        study.submitStudentHomework(2L, 2, 10L, null, "https://files.example.test/original", "original.pdf");
    }

    @Test
    void failedReplacementRollsBackThePrecedingDelete() {
        prepareOriginalSubmission();
        // 严格模式下，超长标题让替换流程的 INSERT 在 DELETE 之后失败。
        assertThrows(DataIntegrityViolationException.class, () -> study.submitStudentHomework(
                2L, 2, 10L, "x".repeat(201), "https://files.example.test/replacement", "new.pdf"));
        assertEquals(List.of("original.pdf"), submittedFiles());
    }

    private record Batch(long activity, int members, int statements, List<Integer> loads) {}

    @Test
    void statementCountsGrowOnlyWhenInsertingAnotherBatch() {
        var single = measure("1 activity", 2, study::listAllActivitiesWithStats);
        assertEquals(1, single.size());
        assertEquals(3L, single.getFirst().get("memberCount"));
        db.update("""
                INSERT INTO study_activity(id,grade,seq_num,current_week,active_week)
                WITH RECURSIVE seq(n) AS (SELECT 2 UNION ALL SELECT n+1 FROM seq WHERE n<100)
                SELECT n,'2025',n,2,2 FROM seq
                """);
        // 旧周期、已删除成员不进统计。其余偶数活动各有一名在组成员。
        db.update("INSERT INTO study_member(activity_id,user_id,week) SELECT id,10,1 FROM study_activity WHERE id>=2");
        db.update("""
                INSERT INTO study_member(activity_id,user_id,week,deleted)
                SELECT id,11,2,1 FROM study_activity WHERE id>=2
                """);
        db.update("""
                INSERT INTO study_member(activity_id,user_id,week)
                SELECT id,12,2 FROM study_activity WHERE id>=5 AND MOD(id,2)=0
                """);
        var expectedCounts = new HashMap<>(Map.of(1L, 3));
        for (var batch : List.of(
                new Batch(2, 4, 4, List.of(2, 2)),
                new Batch(3, 100, 4, Collections.nCopies(10, 10)),
                new Batch(4, 502, 5, List.of(51, 51, 50, 50, 50, 50, 50, 50, 50, 50)))) {
            checkBatch(batch);
            expectedCounts.put(batch.activity(), batch.members());
        }

        var activities = measure("100 activities", 2, study::listAllActivitiesWithStats);
        assertEquals(100, activities.size());
        for (int id = 1; id <= 100; id++) {
            var activity = activities.get(100 - id);
            assertEquals((long) id, activity.get("id"));
            long expected = expectedCounts.getOrDefault((long) id, id % 2 == 0 ? 1 : 0);
            assertEquals(expected, activity.get("memberCount"), "activity " + id);
        }
    }

    private void checkBatch(Batch batch) {
        long activity = batch.activity();
        int count = batch.members();
        int leaders = batch.loads().size();
        db.update("""
                INSERT INTO study_leader(activity_id,user_id,student_id)
                WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<?)
                SELECT ?,n+200,CONCAT('L',n+200) FROM seq
                """, leaders, activity);
        var users = LongStream.range(1000, 1000 + count).boxed().toList();
        int added = measure(count + " members / " + leaders + " leaders", batch.statements(),
                () -> study.batchMemberJoin(activity, users));
        assertEquals(count, added);
        assertEquals(batch.loads(), db.queryForList("""
                SELECT COUNT(*) FROM study_member m JOIN study_leader l
                  ON l.activity_id=m.activity_id AND l.id=m.leader_id
                WHERE m.activity_id=? AND m.week=2 AND m.deleted=0
                GROUP BY l.id ORDER BY l.id
                """, Integer.class, activity));
        assertEquals(0, study.batchMemberJoin(activity, users), "同一名单重复加入不产生新行");
    }

    private boolean isQuery(String sql) {
        return sql.matches("(?i)(SELECT .* FROM |WITH ).*");
    }

    /** 在隔离服务端计数，覆盖 MyBatis 和直接 JDBC。只在被测调用期间开启日志。 */
    private <T> T measure(String label, int expected, ThrowingSupplier<T> call) {
        db.execute("TRUNCATE TABLE mysql.general_log");
        db.execute("SET GLOBAL general_log=ON");
        T result;
        try {
            result = call.get();
        } finally {
            db.execute("SET GLOBAL general_log=OFF");
        }
        var statements = db.queryForList("""
                SELECT CONVERT(argument USING utf8mb4) FROM mysql.general_log
                WHERE command_type IN ('Query','Execute') ORDER BY event_time
                """, String.class).stream()
                .map(sql -> sql.strip().replaceAll("\\s+", " "))
                .filter(sql -> isQuery(sql) || sql.matches("(?i)(INSERT|DELETE|UPDATE|REPLACE) .*"))
                .toList();
        System.out.printf("[SQL] %s: %d%n", label, statements.size());
        for (String sql : statements) {
            if (isQuery(sql)) {
                System.out.println(sql);
                System.out.println(db.queryForObject("EXPLAIN FORMAT=TREE " + sql, String.class));
            } else {
                System.out.println(sql.substring(0, Math.min(100, sql.length())));
            }
        }
        assertEquals(expected, statements.size(), label);
        return result;
    }
}
