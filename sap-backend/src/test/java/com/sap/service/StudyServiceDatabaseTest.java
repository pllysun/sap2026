package com.sap.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.sap.common.BusinessException;
import com.sap.entity.*;
import com.sap.mapper.*;
import com.sap.service.mail.EmailBusinessHooks;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.*;
import java.sql.Connection;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 使用真实 SQL、事务和两个独立连接验证学习小组的跨周、排名及评分约束。 */
class StudyServiceDatabaseTest {
    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
            args = {Connection.class, Integer.class}))
    static class SqlCount implements Interceptor {
        private final java.util.concurrent.atomic.AtomicInteger statements = new java.util.concurrent.atomic.AtomicInteger();

        @Override public Object intercept(Invocation invocation) throws Throwable {
            statements.incrementAndGet();
            return invocation.proceed();
        }

        int reset() {
            return statements.getAndSet(0);
        }
    }

    private final SqlCount counter = new SqlCount();
    private final StudyService service = new StudyService();
    private final CacheService cache = mock(CacheService.class);
    private JdbcTemplate db;
    private TransactionTemplate tx;
    private static final String FILE = "https://files.example.test/homework.pdf";

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute("""
                CREATE TABLE study_activity(id BIGINT AUTO_INCREMENT PRIMARY KEY, grade VARCHAR, seq_num INT,
                  current_week INT, active_week INT, title VARCHAR, status INT, created_at TIMESTAMP, deleted INT DEFAULT 0);
                CREATE TABLE study_leader(id BIGINT AUTO_INCREMENT PRIMARY KEY, activity_id BIGINT, user_id BIGINT,
                  student_id VARCHAR, deleted INT DEFAULT 0, created_at TIMESTAMP);
                CREATE TABLE study_member(id BIGINT AUTO_INCREMENT PRIMARY KEY, activity_id BIGINT, week INT,
                  user_id BIGINT, leader_id BIGINT, deleted INT DEFAULT 0, created_at TIMESTAMP);
                CREATE TABLE study_material(id BIGINT AUTO_INCREMENT PRIMARY KEY, activity_id BIGINT, week INT,
                  file_type INT, user_id BIGINT, title VARCHAR, file_name VARCHAR, file_url VARCHAR,
                  oj_set_id BIGINT, publish_time TIMESTAMP, created_at TIMESTAMP);
                CREATE TABLE study_score(id BIGINT AUTO_INCREMENT PRIMARY KEY, activity_id BIGINT, week INT,
                  member_user_id BIGINT, leader_user_id BIGINT, score INT, comment VARCHAR, created_at TIMESTAMP,
                  UNIQUE(activity_id, week, member_user_id));
                INSERT INTO study_activity(grade,seq_num,current_week,active_week,status) VALUES ('2025',1,1,1,1);
                INSERT INTO study_member(activity_id,week,user_id,deleted) VALUES(1,1,10,0),(1,1,99,1);
                INSERT INTO study_material(activity_id,week,file_type,title) VALUES(1,1,1,'第一次作业');
                """);
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("study", new SpringManagedTransactionFactory(), ds));
        config.setMapUnderscoreToCamelCase(true);
        config.addInterceptor(counter);
        var mappers = List.of(StudyActivityMapper.class, StudyMemberMapper.class, StudyMaterialMapper.class,
                StudyLeaderMapper.class, StudyScoreMapper.class);
        mappers.forEach(config::addMapper);
        var sql = new SqlSessionTemplate(new MybatisSqlSessionFactoryBuilder().build(config));
        mappers.forEach(m -> ReflectionTestUtils.setField(service, "study" + m.getSimpleName().substring(5), sql.getMapper(m)));
        ReflectionTestUtils.setField(service, "cacheService", cache);
        ReflectionTestUtils.setField(service, "settingMapper", mock(SettingMapper.class));
        ReflectionTestUtils.setField(service, "emailHooks", mock(EmailBusinessHooks.class));
    }

    @AfterEach
    void cleanup() {
        db.execute("SHUTDOWN");
    }

    @Test
    void archivedActivitiesAndAutomaticallyAddedLeadersAreWrittenInBulk() {
        TermMapper terms = mock(TermMapper.class);
        ReflectionTestUtils.setField(service, "termMapper", terms);
        var position = new Position();
        position.setId(1);
        when(cache.getAdminPositions()).thenReturn(List.of(position));
        var term = new Term();
        term.setUserId(99L);
        when(terms.selectList(any())).thenReturn(List.of(term, term));
        User user = new User();
        user.setId(99L);
        user.setStudentId("S99");
        when(cache.getUserById(99L)).thenReturn(user);
        db.execute("INSERT INTO study_activity(grade,seq_num,current_week,active_week,status) VALUES ('2024',1,1,1,1)");
        tx.executeWithoutResult(t -> service.createActivity(new StudyActivity()));
        assertEquals(List.of(0, 1, 1), db.queryForList("SELECT status FROM study_activity ORDER BY id", Integer.class));
        assertEquals(List.of("S99"), db.queryForList("SELECT student_id FROM study_leader WHERE activity_id=3", String.class));
    }

    @Test
    void advanceAcrossConsecutiveDueWeeksRetainsUnassignedMembersAndDoesNotSkipAGap() {
        db.execute("""
                INSERT INTO study_material(activity_id,week,file_type,publish_time)
                  VALUES(1,2,1,DATEADD(DAY,-1,NOW())),(1,3,1,DATEADD(DAY,-1,NOW())),
                        (1,4,1,DATEADD(DAY,1,NOW())),(1,5,1,DATEADD(DAY,-1,NOW()));
                """);
        tx.executeWithoutResult(t -> assertEquals(2, service.processScheduledPublish()));
        tx.executeWithoutResult(t -> assertEquals(0, service.processScheduledPublish()));
        assertEquals(List.of(1, 2, 3), db.queryForList(
                "SELECT week FROM study_member WHERE deleted=0 AND user_id=10 AND leader_id IS NULL ORDER BY week", Integer.class));
        assertEquals(1L, service.listAllActivitiesWithStats().getFirst().get("memberCount"));
        var summaries = rows(service.getActivityDetail(1L), "weekSummaries");
        assertEquals(5, summaries.size());
        assertEquals(false, summaries.get(3).get("homeworkPublished"));
        assertEquals(true, summaries.get(3).get("scheduled"));
        assertEquals(0L, summaries.get(3).get("memberCount"));

        StudyLeader leader = new StudyLeader();
        leader.setActivityId(1L);
        leader.setStudentId("s");
        User u = new User();
        u.setId(90L);
        when(cache.getUserByStudentId("s")).thenReturn(u);
        tx.executeWithoutResult(t -> service.addLeader(leader));
        assertEquals(leader.getId(), db.queryForObject("SELECT leader_id FROM study_member WHERE week=3", Long.class));
        tx.executeWithoutResult(t -> service.deleteLeader(leader.getId()));
        assertNull(db.queryForObject("SELECT leader_id FROM study_member WHERE week=3", Long.class));
        tx.executeWithoutResult(t -> service.restoreLeader(leader.getId()));
        assertThrows(BusinessException.class, () -> service.restoreLeader(leader.getId()));
        assertEquals(leader.getId(), db.queryForObject("SELECT leader_id FROM study_member WHERE week=3", Long.class));
        assertNull(db.queryForObject("SELECT leader_id FROM study_member WHERE week=2", Long.class));
    }

    @Test
    void queryCountIsIndependentOfActivityAndMemberCount() {
        db.execute("""
                INSERT INTO study_activity(grade,seq_num,current_week,active_week,status)
                  SELECT '2025',X,1,1,0 FROM SYSTEM_RANGE(2,100);
                INSERT INTO study_leader(activity_id,user_id) SELECT 1,X FROM SYSTEM_RANGE(200,209);
                """);
        var ids = LongStream.rangeClosed(1000,1099).boxed().toList();
        tx.executeWithoutResult(t -> assertEquals(100, service.batchMemberJoin(1L, ids)));
        assertEquals(4, counter.reset(), "读取活动、当前名单、负责人，各一次，再批量写入一次");
        var sizes = db.queryForList("""
                SELECT COUNT(*) FROM study_member WHERE leader_id IS NOT NULL
                GROUP BY leader_id ORDER BY leader_id
                """, Integer.class);
        assertEquals(Collections.nCopies(10,10), sizes);
        var activities = service.listAllActivitiesWithStats();
        assertEquals(2, counter.reset(), "查询活动和当周人数各一次");
        assertEquals(100, activities.size());
        assertEquals(101L, activities.getLast().get("memberCount"));
        assertEquals(0L, activities.getFirst().get("memberCount"));
    }

    @Test
    void batchInsertionBalancesLiveLeaderLoadsAcrossBatches() {
        db.execute("""
                INSERT INTO study_leader(activity_id,user_id) VALUES(1,90),(1,91);
                UPDATE study_member SET leader_id=1 WHERE user_id=10;
                """);
        var ids = LongStream.rangeClosed(10, 512).boxed().toList();
        tx.executeWithoutResult(t -> assertEquals(502, service.batchMemberJoin(1L, ids)));
        assertEquals(List.of(252, 251), db.queryForList(
                "SELECT COUNT(*) FROM study_member WHERE deleted=0 GROUP BY leader_id ORDER BY leader_id", Integer.class));
        assertEquals(0, service.batchMemberJoin(1L, ids));
    }

    @Test
    void identicalTotalsShareRankAcrossPagesAndInPersonalHistory() {
        db.execute("""
                INSERT INTO study_activity(grade,seq_num,current_week,active_week,status) VALUES('2025',2,1,1,1);
                INSERT INTO study_member(activity_id,week,user_id) VALUES(1,1,11),(1,1,12),(2,1,10),(2,1,11);
                INSERT INTO study_score(activity_id,week,member_user_id,score) VALUES
                  (1,1,10,4),(1,2,10,6),(1,1,11,10),(1,1,12,8),(2,1,11,7);
                """);
        for (int page = 1; page <= 3; page++) {
            var rank = service.getRanking(1L, page, 1);
            assertEquals(3, rank.get("total"));
            var record = rows(rank, "records").getFirst();
            assertEquals(page + 9L, record.get("userId"));
            assertEquals(page == 3 ? 3 : 1, record.get("rank"));
            assertEquals(page == 3 ? 8 : 10, record.get("totalScore"));
            var personal = rows(service.getMyScores(page + 9L), "activities").getLast();
            assertEquals(3, personal.get("totalParticipants"));
            assertEquals(record.get("rank").toString(), personal.get("rank").toString());
            assertEquals(record.get("totalScore"), personal.get("totalScore"));
        }
        var unscored = rows(service.getMyScores(10L), "activities").getFirst();
        assertEquals(2L, unscored.get("rank"));
        assertEquals(1, unscored.get("totalParticipants"));
        var beyond = service.getRanking(1L, Integer.MAX_VALUE, 20);
        assertEquals(3, beyond.get("total"));
        assertTrue(rows(beyond, "records").isEmpty());
        assertThrows(BusinessException.class, () -> service.getRanking(1L, 0, 1));
        assertThrows(BusinessException.class, () -> service.getRanking(1L, 1, 0));
        assertEquals(7.3, rows(service.getActivityDetail(1L), "weekSummaries").getFirst().get("avgScore"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows(Map<String, Object> response, String key) {
        return (List<Map<String, Object>>) response.get(key);
    }

    private void race(Runnable first, Runnable second, String reason) throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = tx.execute(t -> {
                first.run();
                var result = executor.submit(() -> tx.executeWithoutResult(other -> second.run()));
                // Wait for actual lock contention on another connection before committing.
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (db.queryForObject("""
                        SELECT COUNT(*) FROM INFORMATION_SCHEMA.SESSIONS
                        WHERE BLOCKER_ID = SESSION_ID()
                        """, Integer.class) == 0) {
                    assertFalse(result.isDone(), "second transaction did not wait for the row lock");
                    assertTrue(System.nanoTime() < deadline, "no blocked session");
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
                }
                return result;
            });
            var error = assertThrows(ExecutionException.class, () -> pending.get(5, TimeUnit.SECONDS));
            assertInstanceOf(BusinessException.class, error.getCause());
            assertTrue(error.getCause().getMessage().contains(reason), error.getCause().getMessage());
        }
    }

    enum Change { DELETE, REPLACE, LATE }

    @ParameterizedTest
    @EnumSource(Change.class)
    void gradingFirstFreezesTheReviewedSubmission(Change change) throws Exception {
        var score = prepareReview(change);
        assertThrows(BusinessException.class, () -> service.rescore(score));
        race(() -> service.score(score), () -> changeSubmission(change), "已评分");
        assertEquals(8, db.queryForObject("SELECT score FROM study_score", Integer.class));
        assertEquals(change == Change.LATE ? List.of() : List.of("one.pdf"), submissionNames());
        score.setScore(9);
        tx.executeWithoutResult(t -> service.rescore(score));
        assertEquals(9, db.queryForObject("SELECT score FROM study_score", Integer.class));
    }

    @ParameterizedTest
    @EnumSource(Change.class)
    void changingSubmissionFirstRejectsTheStaleReview(Change change) throws Exception {
        var score = prepareReview(change);
        race(() -> changeSubmission(change), () -> service.score(score), "提交已变更");
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM study_score", Integer.class));
        assertEquals(change == Change.DELETE ? List.of() : List.of("two.pdf"), submissionNames());
    }

    private StudyScore prepareReview(Change change) {
        db.execute("INSERT INTO study_leader(activity_id,user_id) VALUES(1,90)");
        StudyScore score = new StudyScore();
        score.setActivityId(1L);
        score.setWeek(1);
        score.setLeaderUserId(90L);
        score.setMemberUserId(10L);
        score.setScore(8);
        score.setComment("全部步骤清晰，还可以进一步精简");
        if (change == Change.LATE) {
            tx.executeWithoutResult(t -> service.nextWeek(1L));
        } else {
            tx.executeWithoutResult(t -> service.submitStudentHomework(1L, 1, 10L, null, FILE, "one.pdf"));
            score.setExpectedSubmissionId(db.queryForObject("SELECT id FROM study_material WHERE file_type=2", Long.class));
        }
        return score;
    }

    private void changeSubmission(Change change) {
        switch (change) {
            case DELETE -> service.deleteMySubmission(1L, 1, 10L);
            case REPLACE -> service.submitStudentHomework(1L, 1, 10L, null, FILE, "two.pdf");
            case LATE -> service.lateSubmitStudentHomework(1L, 1, 10L, null, FILE, "two.pdf");
        }
    }

    private List<String> submissionNames() {
        return db.queryForList("SELECT file_name FROM study_material WHERE file_type=2", String.class);
    }

    @Test
    void lateSubmissionIsLimitedToPublishedPastWeeksWithMembershipAndNoPriorSubmission() {
        tx.executeWithoutResult(t -> service.nextWeek(1L));
        assertThrows(BusinessException.class, () -> service.lateSubmitStudentHomework(1L, 2, 10L, null, FILE, "two.pdf"));
        assertThrows(BusinessException.class, () -> service.lateSubmitStudentHomework(1L, 1, 99L, null, FILE, "one.pdf"));
        assertThrows(BusinessException.class, () -> service.deleteMySubmission(1L, 1, 10L));
        tx.executeWithoutResult(t -> service.lateSubmitStudentHomework(1L, 1, 10L, null, FILE, "one.pdf"));
        assertThrows(BusinessException.class, () -> service.lateSubmitStudentHomework(1L, 1, 10L, null, FILE, "two.pdf"));
        assertEquals("one.pdf", db.queryForObject("SELECT file_name FROM study_material WHERE file_type=2", String.class));
        assertThrows(BusinessException.class, () -> service.deleteMySubmission(1L, 2, 10L));
        db.execute("INSERT INTO study_material(activity_id,week,file_type,publish_time) VALUES(1,2,1,DATEADD(DAY,1,NOW()))");
        assertThrows(BusinessException.class, () -> service.submitStudentHomework(1L, 2, 10L, null, FILE, "two.pdf"));
        db.execute("UPDATE study_material SET publish_time=NULL,oj_set_id=7 WHERE week=2");
        assertThrows(BusinessException.class, () -> service.submitStudentHomework(1L, 2, 10L, null, FILE, "two.pdf"));
        db.execute("UPDATE study_material SET file_url='https://files.example.test/task.pdf' WHERE week=2");
        tx.executeWithoutResult(t -> service.submitStudentHomework(1L, 2, 10L, null, FILE, "two.pdf"));
        assertThrows(BusinessException.class, () -> service.submitStudentHomework(1L, 2, 10L, null, "", "two.pdf"));
        assertThrows(BusinessException.class, () -> service.submitStudentHomework(1L, 2, 10L, null, "file", "two.pdf"));
        tx.executeWithoutResult(t -> service.closeActivity(1L));
        assertThrows(BusinessException.class, () -> service.deleteMySubmission(1L, 2, 10L));
    }
}
