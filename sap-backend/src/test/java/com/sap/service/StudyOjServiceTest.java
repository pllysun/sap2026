package com.sap.service;

import cn.dev33.satoken.stp.StpUtil;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.sap.common.BusinessException;
import com.sap.controller.StudyController;
import com.sap.entity.StudyMaterial;
import com.sap.mapper.*;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.LocalCacheScope;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 通过真实 MyBatis、H2 与控制器验证排期、题单关联和进度，不启动判题。 */
class StudyOjServiceTest {
    private JdbcTemplate db;
    private SqlSession session;
    private MockedStatic<StpUtil> auth;
    private final StudyService study = new StudyService();
    private final StudyController api = new StudyController();
    private static final String FILE = "https://files.example.test/a.pdf";

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(ds);
        db.execute("""
                CREATE TABLE study_activity(id BIGINT PRIMARY KEY,grade VARCHAR,seq_num INT,current_week INT,
                  active_week INT,title VARCHAR,status INT,created_at TIMESTAMP,deleted INT);
                INSERT INTO study_activity VALUES (7,'2025',1,2,2,'练习',1,NOW(),0);
                CREATE TABLE study_material(id BIGINT AUTO_INCREMENT PRIMARY KEY,activity_id BIGINT,week INT,
                  file_type INT,user_id BIGINT,title VARCHAR,file_name VARCHAR NOT NULL,file_url VARCHAR NOT NULL,
                  oj_set_id BIGINT,publish_time TIMESTAMP,created_at TIMESTAMP);
                CREATE TABLE study_member(activity_id BIGINT,week INT,user_id BIGINT,leader_id BIGINT,deleted INT);
                INSERT INTO study_member VALUES(7,2,1,9,0),(7,2,2,10,0),(7,2,3,NULL,0),(7,1,4,9,0),
                  (7,2,5,9,1),(8,2,6,9,0),(7,1,1,9,0);
                CREATE TABLE study_leader(id BIGINT,activity_id BIGINT,user_id BIGINT,deleted INT);
                INSERT INTO study_leader VALUES(9,7,90,0),(10,7,100,0),(11,7,110,1),(12,8,120,0);
                CREATE TABLE sys_user(id BIGINT,name VARCHAR);
                INSERT INTO sys_user VALUES(1,'甲'),(2,'乙'),(3,'丙'),(4,'丁'),(5,'戊'),(6,'己');
                CREATE TABLE study_score(id BIGINT,activity_id BIGINT,week INT,member_user_id BIGINT,
                  leader_user_id BIGINT,score INT,comment VARCHAR,created_at TIMESTAMP);
                INSERT INTO study_score VALUES(1,7,2,1,90,8,'不错',NOW());
                CREATE TABLE oj_problem_set(id BIGINT,name VARCHAR,status VARCHAR,mode VARCHAR,access_type VARCHAR);
                INSERT INTO oj_problem_set VALUES(10,'Java 入门','PUBLISHED','PRACTICE','PUBLIC'),
                  (11,'第二份','PUBLISHED','PRACTICE','PUBLIC'),(12,'比赛','PUBLISHED','CONTEST','PUBLIC'),
                  (13,'归档','ARCHIVED','PRACTICE','PUBLIC'),(14,'内部','PUBLISHED','PRACTICE','WHITELIST'),
                  (15,'草稿','DRAFT','PRACTICE','PUBLIC'),(16,'已作废','PUBLISHED','PRACTICE','PUBLIC');
                CREATE TABLE oj_problem_set_item(id BIGINT,problem_set_id BIGINT,active BOOLEAN,
                  revision BIGINT,validation_signature VARCHAR,modes_json VARCHAR);
                INSERT INTO oj_problem_set_item SELECT id,id,id<>16,2,'V2','["STDIO"]' FROM oj_problem_set;
                INSERT INTO oj_problem_set_item VALUES(101,10,TRUE,2,'V2','["STDIO"]'),(102,10,FALSE,2,'V2','["STDIO"]');
                CREATE TABLE oj_submission(user_id BIGINT,problem_set_id BIGINT,problem_set_item_id BIGINT,
                  revision BIGINT,validation_signature VARCHAR,mode VARCHAR,status VARCHAR,kind VARCHAR,accepted_at BIGINT);
                """);
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("study", new JdbcTransactionFactory(), ds));
        config.setMapUnderscoreToCamelCase(true);
        config.setLocalCacheScope(LocalCacheScope.STATEMENT);
        var mappers = List.of(StudyActivityMapper.class, StudyMaterialMapper.class, StudyLeaderMapper.class,
                StudyMemberMapper.class, StudyScoreMapper.class);
        mappers.forEach(config::addMapper);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true);
        mappers.forEach(m -> ReflectionTestUtils.setField(study, "study" + m.getSimpleName().substring(5), session.getMapper(m)));
        var oj = new StudyOjService(db);
        ReflectionTestUtils.setField(study, "studyOjService", oj);
        ReflectionTestUtils.setField(study, "homeworkPreviewService", mock(HomeworkPreviewService.class));
        ReflectionTestUtils.setField(study, "settingMapper", mock(SettingMapper.class));
        ReflectionTestUtils.setField(study, "cacheService", mock(CacheService.class));
        ReflectionTestUtils.setField(api, "studyService", study);
        ReflectionTestUtils.setField(api, "studyOjService", oj);
        ReflectionTestUtils.setField(api, "homeworkImageService", mock(HomeworkImageService.class));
        auth = mockStatic(StpUtil.class);
        auth.when(StpUtil::getLoginId).thenReturn(77L);
    }

    @AfterEach
    void close() {
        if (auth != null) auth.close();
        if (session != null) session.close();
        db.execute("DROP ALL OBJECTS");
    }

    private void publish(int setId) {
        api.uploadHomework(Map.of("activityId",7,"week",2,"ojSetId",setId));
    }

    private Object group(long user) {
        auth.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        return api.homeworkOjProgress(7L,2).getData();
    }

    @Test
    void searchAndScheduleValidateEveryNewBindingBeforeReplacingOldOne() {
        assertEquals(List.of(Map.of("id",10L,"name","Java 入门","total",2)), api.homeworkOjSets(" java ").getData());
        assertEquals(2, ((List<?>) api.homeworkOjSets("").getData()).size());
        publish(10);
        for (int id : List.of(12,13,14,15,16,99)) assertThrows(BusinessException.class, () -> publish(id));
        assertThrows(BusinessException.class, () -> api.uploadHomework(Map.of("activityId",7,"week",2,"ojSetId","abc")));
        assertThrows(BusinessException.class, () -> api.uploadHomework(Map.of("activityId",7,"week",2,"fileUrl"," ")));
        var row = study.getHomeworkSchedule(7L).getFirst();
        assertEquals("Java 入门",row.get("ojSetName"));
        assertEquals(10L,row.get("ojSetId"));
        assertEquals("OJ 练习",row.get("title"));
        assertEquals("",row.get("fileUrl"));
        assertEquals(false,row.get("ojUnavailable"));

        api.uploadHomework(Map.of("activityId",7,"week",2,"fileUrl",FILE,"ojSetId",11));
        assertEquals("第二份",study.getHomeworkSchedule(7L).getFirst().get("ojSetName"));
        db.update("UPDATE oj_problem_set SET access_type='WHITELIST' WHERE id=11");
        var unavailable = study.getHomeworkSchedule(7L).getFirst();
        assertEquals(true,unavailable.get("ojUnavailable"));
        assertFalse(unavailable.containsKey("ojSetId"));
        var status = study.getMyStatus(1L);
        assertEquals(Map.of("available",false),status.get("ojProgress"));
        assertEquals(FILE,((StudyMaterial)status.get("homework")).getFileUrl());
        assertFalse(JSON.toJSONString(status).contains("ojSetId"));
        assertEquals(Map.of("available",false),group(90));

        api.uploadHomework(Map.of("activityId",7,"week",2,"fileUrl",FILE));
        assertNull(study.getMyStatus(1L).get("ojProgress"));
        assertNull(group(90));
        assertEquals(FILE,study.getHomeworkSchedule(7L).getFirst().get("fileUrl"));
        publish(10);
        api.deleteHomework(7L,2);
        assertNull(study.getMyStatus(1L).get("homework"));
        assertNull(group(90));
    }

    @Test
    void progressUsesOnlyCurrentOfficialResultsAndLeavesTheManualScoreUntouched() {
        db.execute("""
                INSERT INTO oj_submission VALUES
                  (1,10,10,2,'V2','STDIO','AC','SUBMIT',1),(1,10,10,2,'V2','STDIO','AC','SUBMIT',2),
                  (1,10,101,2,'V2','STDIO','WA','SUBMIT',3),(1,10,101,2,'V2','STDIO','WA','SUBMIT',4),
                  (1,10,101,2,'V2','STDIO','CE','SUBMIT',5),(1,10,101,2,'V2','STDIO','AC','RUN',6),
                  (1,10,102,2,'V2','STDIO','AC','SUBMIT',7),(1,10,101,1,'V2','STDIO','AC','SUBMIT',8),
                  (1,10,101,2,'V1','STDIO','AC','SUBMIT',9),(1,10,101,2,'V2','FUNCTION','AC','SUBMIT',10),
                  (1,11,11,2,'V2','STDIO','AC','SUBMIT',11),(1,NULL,NULL,2,'V2','STDIO','AC','SUBMIT',12),
                  (1,10,101,2,'V2','STDIO','AC','SUBMIT',NULL),(2,10,101,2,'V2','STDIO','RE','SUBMIT',1);
                """);
        publish(10);
        var status = study.getMyStatus(1L);
        assertEquals(Map.of("available",true,"setId",10L,"setName","Java 入门","total",2,
                "solved",1,"submissions",5L,"errors",Map.of("WA",2L,"CE",1L)),status.get("ojProgress"));
        assertEquals(false,status.get("submitted"));
        assertEquals(Map.of("available",true,"setId",10L,"setName","Java 入门","total",2,
                "members",List.of(Map.of("userId",1L,"userName","甲","solved",1,
                        "submissions",5L,"errors",Map.of("WA",2L,"CE",1L)))),group(90));
        auth.when(() -> StpUtil.hasRole("2")).thenReturn(true);
        var members = (List<?>) ((Map<?,?>)group(77)).get("members");
        assertEquals(3,members.size());
        assertEquals(Map.of("userId",2L,"userName","乙","solved",0,"submissions",1L,
                "errors",Map.of("RE",1L)),members.get(1));
        assertEquals(Map.of("userId",3L,"userName","丙","solved",0,"submissions",0L,"errors",Map.of()),members.get(2));
        db.update("UPDATE oj_submission SET status='AC' WHERE accepted_at=3");
        assertEquals(2,((Map<?,?>)study.getMyStatus(1L).get("ojProgress")).get("solved"));
        db.update("UPDATE oj_problem_set_item SET active=FALSE WHERE id=10");
        assertEquals(1,((Map<?,?>)study.getMyStatus(1L).get("ojProgress")).get("total"));
        publish(11);
        assertEquals(1L,((Map<?,?>)study.getMyStatus(1L).get("ojProgress")).get("submissions"));
        assertEquals(status.get("weekScore"),study.getMyStatus(1L).get("weekScore"));
        assertEquals(14,db.queryForObject("SELECT COUNT(*) FROM oj_submission",Integer.class));
    }

    @Test
    void immediateFutureHomeworkWaitsForSchedulerBeforeMemberCanSeeIt() {
        db.execute("ALTER TABLE study_member ADD COLUMN created_at TIMESTAMP");
        db.execute("ALTER TABLE study_leader ADD COLUMN created_at TIMESTAMP");
        db.execute("ALTER TABLE study_leader ADD COLUMN student_id VARCHAR");
        api.uploadHomework(Map.of("activityId",7,"week",3,"ojSetId",10));
        var scheduled = study.getHomeworkSchedule(7L).getFirst();
        assertNotNull(scheduled.get("publishTime"));
        assertEquals(2, db.queryForObject("SELECT current_week FROM study_activity WHERE id=7",Integer.class));
        assertNull(study.getMyStatus(1L).get("ojProgress"));
        assertEquals(1, study.processScheduledPublish());
        assertEquals(0, study.processScheduledPublish());
        assertEquals(3, db.queryForObject("SELECT active_week FROM study_activity WHERE id=7",Integer.class));
        assertEquals("Java 入门", ((Map<?,?>) study.getMyStatus(1L).get("ojProgress")).get("setName"));
    }

    @Test
    void scheduledAndOutOfScopeHomeworkIsHidden() {
        api.uploadHomework(Map.of("activityId",7,"week",2,"ojSetId",10,"publishTime","2099-12-01 09:00"));
        assertEquals(false,study.getHomeworkSchedule(7L).getFirst().get("published"));
        assertNull(study.getMyStatus(1L).get("homework"));
        assertNull(group(90));
        publish(10);
        assertEquals(true,study.getMyStatus(90L).get("isLeader"));
        for (long id : List.of(4L,5L,6L,90L)) {
            var status = study.getMyStatus(id);
            assertNull(status.get("ojProgress"));
            assertNull(status.get("homework"));
        }
        for (long id : List.of(1L,110L,120L)) {
            assertThrows(BusinessException.class, () -> group(id));
        }
        assertThrows(BusinessException.class, () -> api.homeworkOjProgress(7L,0));
        api.uploadHomework(Map.of("activityId",7,"week",1,"ojSetId",10));
        assertEquals(List.of(),study.getMyStatus(1L).get("lateSubmissionWeeks"));
        api.uploadHomework(Map.of("activityId",7,"week",1,"ojSetId",10,"fileUrl",FILE));
        assertEquals(List.of(1),study.getMyStatus(1L).get("lateSubmissionWeeks"));
        assertEquals(List.of(),study.getMyStatus(2L).get("lateSubmissionWeeks"));
        db.update("INSERT INTO study_score VALUES(2,7,1,1,90,9,'OK',NOW())");
        assertEquals(List.of(),study.getMyStatus(1L).get("lateSubmissionWeeks"));
    }
}
