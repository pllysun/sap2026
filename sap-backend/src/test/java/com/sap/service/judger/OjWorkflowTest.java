package com.sap.service.judger;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.common.BusinessException;
import com.sap.common.Result;
import com.sap.config.judger.*;
import com.sap.controller.judger.*;
import com.sap.dto.judger.*;
import com.sap.entity.judger.*;
import com.sap.mapper.judger.*;
import com.sap.vo.judger.JudgeResult;
import com.sap.vo.judger.JudgeStage;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.LocalCacheScope;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercise public and admin API flows against MyBatis and H2. All verdicts are local fixtures. */
class OjWorkflowTest {
    private JdbcTemplate db;
    private SqlSession session;
    private MockedStatic<StpUtil> login;
    private final JudgerProperties config = new JudgerProperties();
    private final JudgerNodes nodes = mock(JudgerNodes.class);
    private final JudgeEngine engine = mock(JudgeEngine.class);
    private final GoJudgeClient client = mock(GoJudgeClient.class);
    private OjService oj;
    private OjSnapshotService snapshots;
    private OjRuntimeLogService logs;
    private OjProblemSetAdminController editor;
    private OjProblemSetController library;
    private OjAdminController admin;
    private OjController student;
    private static final Long USER = 42L;

    @BeforeEach
    void setup() throws Exception {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (var connection = ds.getConnection()) {
            H2JudgeCompatibility.register(connection);
        }
        db = new JdbcTemplate(ds);
        db.execute("""
            CREATE TABLE sys_user(id BIGINT,name VARCHAR,nickname VARCHAR,student_id VARCHAR,status INT,deleted INT);
            INSERT INTO sys_user VALUES(42,'测试甲','甲','101',1,0),(43,'测试乙','乙','102',1,0);
            CREATE TABLE oj_problem(id BIGINT AUTO_INCREMENT PRIMARY KEY, slug VARCHAR UNIQUE,title VARCHAR,
              difficulty VARCHAR,status VARCHAR,sort_order BIGINT,revision BIGINT,pack_json VARCHAR,
              validation_signature VARCHAR,validation_job_id BIGINT,created_at TIMESTAMP,updated_at TIMESTAMP);
            CREATE TABLE oj_language(id BIGINT AUTO_INCREMENT PRIMARY KEY,language_key VARCHAR UNIQUE,label VARCHAR,
              version VARCHAR,enabled BOOLEAN,time_limit_ms INT,memory_limit_mb INT,updated_at TIMESTAMP);
            CREATE TABLE oj_submission(id BIGINT AUTO_INCREMENT PRIMARY KEY,problem_id BIGINT,user_id BIGINT,
              problem_set_id BIGINT,problem_set_item_id BIGINT,accepted_at BIGINT,request_key VARCHAR,
              result_version INT,validation_signature VARCHAR,revision BIGINT,kind VARCHAR,language VARCHAR,
              mode VARCHAR,status VARCHAR,ever_accepted BOOLEAN,node_id BIGINT,node_name VARCHAR,attempt INT,
              code VARCHAR,snapshot_json VARCHAR,snapshot_key VARCHAR,result_json VARCHAR,passed_cases INT,
              total_cases INT,created_at TIMESTAMP,started_at TIMESTAMP,finished_at TIMESTAMP,
              UNIQUE(user_id,request_key));
            CREATE TABLE oj_runtime_log(id BIGINT AUTO_INCREMENT PRIMARY KEY,job_id BIGINT,event VARCHAR,
              level VARCHAR,status VARCHAR,node_name VARCHAR,created_at TIMESTAMP);
            CREATE TABLE oj_execution_snapshot(id VARCHAR PRIMARY KEY,payload_json VARCHAR,created_at TIMESTAMP);
            CREATE TABLE oj_problem_set(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR,description VARCHAR,
              mode VARCHAR,status VARCHAR,access_type VARCHAR,students_json VARCHAR,languages_json VARCHAR,
              starts_at BIGINT,ends_at BIGINT,public_code BOOLEAN,revision BIGINT,created_at BIGINT,updated_at BIGINT);
            CREATE TABLE oj_problem_set_participant(id BIGINT AUTO_INCREMENT PRIMARY KEY,problem_set_id BIGINT,
              user_id BIGINT,joined_at BIGINT,disqualified BOOLEAN,reason VARCHAR,UNIQUE(problem_set_id,user_id));
            CREATE TABLE oj_problem_set_audit(id BIGINT AUTO_INCREMENT PRIMARY KEY,problem_set_id BIGINT,
              actor_id BIGINT,job_id BIGINT,action VARCHAR,reason VARCHAR,created_at BIGINT);
            CREATE TABLE oj_problem_set_item(id BIGINT AUTO_INCREMENT PRIMARY KEY,problem_set_id BIGINT,
              problem_id BIGINT,sort_order INT,title VARCHAR,difficulty VARCHAR,source_platform VARCHAR,
              tags_json VARCHAR,modes_json VARCHAR,revision BIGINT,validation_signature VARCHAR,
              active BOOLEAN,cancel_reason VARCHAR,snapshot_json VARCHAR,UNIQUE(problem_set_id,problem_id));
            """);
        var cfg = new MybatisConfiguration();
        cfg.setEnvironment(new Environment("oj", new JdbcTransactionFactory(), ds));
        cfg.setMapUnderscoreToCamelCase(true);
        cfg.setLocalCacheScope(LocalCacheScope.STATEMENT);
        List.of(OjProblemMapper.class, OjLanguageMapper.class, OjSubmissionMapper.class, OjProblemSetMapper.class,
                OjProblemSetItemMapper.class, OjProblemSetAuditMapper.class, OjProblemSetParticipantMapper.class,
                OjRuntimeLogMapper.class, OjExecutionSnapshotMapper.class).forEach(cfg::addMapper);
        session = new MybatisSqlSessionFactoryBuilder().build(cfg).openSession(true);
        var users = OjTestSupport.activeUsers();
        var jobs = session.getMapper(OjSubmissionMapper.class);
        var json = new ObjectMapper().findAndRegisterModules();
        snapshots = new OjSnapshotService(json,session.getMapper(OjExecutionSnapshotMapper.class),jobs);
        logs = new OjRuntimeLogService(session.getMapper(OjRuntimeLogMapper.class));
        when(nodes.overview()).thenReturn(Map.of("capacity",4,"availableSlots",3,"nodes",List.of("internal")));
        when(nodes.freeSlots()).thenReturn(3);
        config.setEnabled(true);
        oj = new OjService(session.getMapper(OjProblemMapper.class),session.getMapper(OjLanguageMapper.class),
                jobs,json,engine,client,config,logs,nodes,snapshots,users);
        ReflectionTestUtils.setField(oj,"executionEvents",mock(OjExecutionEvents.class));
        oj.initialize();
        var sets = new OjProblemSetService(session.getMapper(OjProblemSetMapper.class),
                session.getMapper(OjProblemSetItemMapper.class),session.getMapper(OjProblemSetParticipantMapper.class),
                session.getMapper(OjProblemSetAuditMapper.class),jobs,users,oj,new OjContestScoringService(),config,db);
        var progress = new OjProgressService(jobs);
        var insights = new OjInsightsService(db,oj);
        editor = new OjProblemSetAdminController(sets);
        library = new OjProblemSetController(sets,progress);
        student = new OjController(oj,progress,insights);
        admin = new OjAdminController(oj,insights);
        login = mockStatic(StpUtil.class);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(USER);
    }

    @AfterEach
    void cleanup() {
        if (login != null) login.close();
        if (oj != null) oj.shutdown();
        if (session != null) session.close();
        db.execute("DROP ALL OBJECTS");
        verifyNoInteractions(client);
    }

    static Map<?,?> data(Result<?> response) {
        assertEquals(200,response.getCode());
        return (Map<?,?>)response.getData();
    }

    static Long id(Result<?> response) {
        return (Long)data(response).get("id");
    }

    static Map<?,?> first(Result<?> response, String key) {
        return (Map<?,?>)((List<?>)data(response).get(key)).getFirst();
    }

    private ProblemPack pack(String slug) {
        var pack = new ProblemPack();
        pack.setSlug(slug);
        pack.setTitle("样例 " + slug);
        pack.setDifficulty("EASY");
        pack.setDescription("样例描述");
        pack.setSourcePlatform("ORIGINAL");
        pack.setSourceNote("本地样例");
        pack.setModes(List.of("STDIO","FUNCTION"));
        for (var lang : oj.languageList(false)) {
            var profile = new ProblemPack.Profile();
            profile.setStarterStdio("stdio template");
            profile.setStarterFunction("function template");
            profile.setFunctionDriver("driver __USER_CODE__");
            pack.getProfiles().put(lang.getLanguageKey(),profile);
            pack.getReferences().put(lang.getLanguageKey(),Map.of("STDIO","private reference","FUNCTION","private reference"));
        }
        for (boolean sample : List.of(true,false)) {
            var test = new ProblemPack.TestCase();
            test.setName(sample ? "example" : "hidden case");
            test.setSample(sample);
            test.setInput("1");
            test.setExpectedOutput("1");
            test.setAcceptedOutputs(List.of("01"));
            pack.getCases().add(test);
        }
        return pack;
    }

    private Long published(String slug) {
        Long id = id(admin.create(pack(slug)));
        db.update("UPDATE oj_problem SET validation_signature=? WHERE id=?",oj.currentSignature(),id);
        admin.status(id,Map.of("status","PUBLISHED"));
        return id;
    }

    private SubmitRequest request(Long problem) {
        var r = new SubmitRequest();
        r.setProblemId(problem);
        r.setLanguage("java");
        r.setMode("STDIO");
        r.setCode("synthetic fixture");
        r.setRequestKey(UUID.randomUUID().toString());
        return r;
    }

    private ProblemSetRequest set(Long... problems) {
        var request = new ProblemSetRequest();
        request.setName("周练习");
        for (Long id : problems) {
            var item = new ProblemSetRequest.Item();
            item.setProblemId(id);
            item.setModes(List.of("STDIO"));
            request.getItems().add(item);
        }
        return request;
    }

    private void finish(Long job) {
        db.update("""
            UPDATE oj_submission SET status='AC',passed_cases=2,total_cases=2,
              started_at=NOW(),finished_at=NOW(),result_json='{"timeMs":12,"memoryBytes":2048}' WHERE id=?
            """,job);
    }

    @Test
    void validatePublishAndEditMaintainRevisionsAndProtectHiddenCases() {
        var pack = pack("exercise");
        Long problem = id(admin.create(pack));
        assertThrows(BusinessException.class,() -> admin.create(pack));
        assertThrows(BusinessException.class,() -> student.detail(problem));
        assertThrows(BusinessException.class,() -> admin.status(problem,Map.of("status","PUBLISHED")));
        Long job = id(admin.validate(problem));
        assertThrows(BusinessException.class,() -> admin.validate(problem));
        assertEquals("VALIDATE",data(admin.job(job)).get("kind"));
        assertThrows(BusinessException.class,() -> student.submission(job));
        finish(job);
        db.update("UPDATE oj_problem SET validation_signature=? WHERE id=?",oj.currentSignature(),problem);
        admin.status(problem,Map.of("status","PUBLISHED"));
        assertEquals(true,data(admin.detail(problem)).get("validated"));
        assertTrue(data(admin.detail(problem)).containsKey("pack"));
        var view = data(student.detail(problem));
        assertEquals(1,((List<?>)view.get("samples")).size());
        assertFalse(view.toString().contains("hidden case"));
        assertFalse(view.toString().contains("private reference"));
        assertEquals(1,((Number)data(admin.list("样例","EASY",1,20)).get("total")).intValue());
        assertEquals(1,data(student.list(null,null,null,null,null,1,20)).get("total"));
        assertTrue(data(student.filters()).toString().contains("ORIGINAL"));
        assertEquals(1,((List<?>)data(student.progress(List.of(problem,problem))).get("records")).size());
        assertThrows(BusinessException.class,() -> student.progress(List.of()));
        assertThrows(BusinessException.class,() -> student.progress(List.of(-1L)));
        var update = new UpdateProblemRequest();
        update.setRevision(1L);
        update.setPack(pack);
        assertEquals(2L,data(admin.update(problem,update)).get("revision"));
        assertThrows(BusinessException.class,() -> admin.update(problem,update));
        assertThrows(BusinessException.class,() -> student.detail(problem));
        assertNull(data(admin.detail(problem)).get("validationJobId"));
    }

    @Test
    void languageLimitsAndProblemOrderAreVersioned() {
        Long one = published("one"), two = published("two");
        var order = new OrderRequest();
        order.setExpected(List.of(one,two));
        order.setIds(List.of(two,one));
        assertEquals(2,oj.learningCatalog().get("total"));
        assertEquals(0,oj.list(true,null,null,"not-found",null,null,1,20).get("total"));
        assertEquals(0,oj.list(true,null,null,null,"not-found",null,1,20).get("total"));
        assertEquals(0,oj.list(true,null,null,null,null,"not-found",1,20).get("total"));
        admin.order(order);
        assertEquals(two,first(admin.order(),"records").get("id"));
        assertEquals(two,oj.orderedProblems().getFirst().getId());
        assertThrows(BusinessException.class,() -> admin.order(order));
        order.setExpected(List.of(two,one));
        order.setIds(List.of(one,one));
        assertThrows(BusinessException.class,() -> admin.order(order));
        assertEquals(5,((List<?>)student.languages().getData()).size());
        assertEquals(5,((List<?>)admin.languages().getData()).size());
        var java = oj.languageList(true).get(2);
        java.setMemoryLimitMb(64);
        assertThrows(BusinessException.class,() -> admin.languages(List.of(java)));
        java.setMemoryLimitMb(256);
        java.setTimeLimitMs(2500);
        admin.languages(List.of(java));
        assertEquals(2500,oj.languageList(false).get(2).getTimeLimitMs());
        assertThrows(BusinessException.class,() -> student.detail(one));
        assertFalse(data(admin.health()).containsKey("nodes"));
        assertEquals(Map.of("available",true,"availableSlots",3,"freeSlots",3,"capacity",4),data(student.runtime()));
    }

    @Test
    void standaloneJobsKeepPersonalHistorySeparateAndPreserveSnapshots() throws Exception {
        Long p = published("personal");
        var request = request(p);
        request.setInput("custom");
        Long run = id(student.run(request));
        request.setInput(null);
        Long job = id(student.submit(request));
        assertThrows(BusinessException.class,() -> student.submit(request));
        assertThrows(BusinessException.class,() -> student.performance(job));
        assertEquals(2,((List<?>)data(admin.monitor(0)).get("queue")).size());
        finish(run);
        finish(job);
        assertEquals(2,((List<?>)student.history(p,1).getData()).size());
        assertEquals("AC",data(student.submission(job)).get("status"));
        assertEquals("synthetic fixture",data(admin.submittedCode(job)).get("code"));
        assertEquals(true,data(student.performance(job)).get("comparable"));
        assertEquals(false,data(student.performance(run)).get("comparable"));
        assertEquals(1L,data(student.ranking(p,"java","STDIO")).get("participants"));
        assertEquals(1,((Number)first(student.leaderboard(),"records").get("acCount")).intValue());
        assertFalse(data(admin.monitorJob(job)).toString().contains("synthetic fixture"));
        assertThrows(BusinessException.class,() -> admin.monitorJob(991L));
        db.update("DELETE FROM oj_runtime_log WHERE job_id=?",job);
        assertEquals(3,((List<?>)data(admin.monitorJob(job)).get("timeline")).size());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM oj_execution_snapshot",Integer.class));
        var compact = db.queryForObject("SELECT snapshot_json FROM oj_submission WHERE id=?",String.class,job);
        var original = snapshots.resolve(compact);
        db.update("UPDATE oj_submission SET snapshot_json=?, snapshot_key=NULL, validation_signature=NULL WHERE id=?",
                original.toString(),job);
        snapshots.compactHistory();
        snapshots.compactHistory();
        assertEquals(original,snapshots.resolve(db.queryForObject("SELECT snapshot_json FROM oj_submission WHERE id=?",String.class,job)));
        assertEquals(oj.currentSignature(),db.queryForObject("SELECT validation_signature FROM oj_submission WHERE id=?",String.class,job));
        assertEquals("AC",data(student.submission(job)).get("status"));
        db.update("UPDATE oj_runtime_log SET created_at=DATEADD('DAY',-40,NOW()) WHERE event='STARTUP'");
        logs.prune();
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM oj_runtime_log WHERE event='STARTUP'",Integer.class));
        config.setDailySubmissionLimit(2);
        assertThrows(BusinessException.class,() -> student.submit(request));
        login.when(StpUtil::getLoginIdAsLong).thenReturn(43L);
        assertThrows(BusinessException.class,() -> student.submission(job));
        assertEquals(List.of(),student.history(p,1).getData());
    }

    @Test
    void practiceSetTracksOnlyValidFormalAttemptsAndAppliesChangesToBothViews() {
        Long a = published("a"), b = published("b");
        var draft = set(a,b);
        Long id = id(editor.create(draft));
        assertThrows(BusinessException.class,() -> library.detail(id));
        assertThrows(BusinessException.class,() -> library.join(id));
        draft.setRevision(1L);
        draft.setDescription("周作业");
        assertEquals(2L,data(editor.update(id,draft)).get("revision"));
        assertThrows(BusinessException.class,() -> editor.update(id,draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        assertEquals("DRAFT",data(editor.copy(id)).get("status"));
        assertEquals(2,data(editor.list(null,"PRACTICE",1)).get("total"));
        assertEquals(1,data(library.list("周","PRACTICE",1)).get("total"));
        assertEquals(List.of(),data(library.list("周","PRACTICE",2)).get("records"));
        assertEquals(false,first(library.list(null,null,1),"records").get("joined"));
        Long item = (Long) first(library.detail(id),"items").get("id");
        assertEquals(id,data(library.problem(id,item)).get("problemSetId"));
        assertFalse(data(library.problem(id,item)).toString().contains("private reference"));
        var request = request(a);
        request.setInput("custom");
        Long sample = id(library.run(id,item,request));
        assertEquals(sample,id(library.run(id,item,request)));
        request.setInput("new");
        assertThrows(BusinessException.class,() -> library.run(id,item,request));
        finish(sample);
        assertEquals(0,data(library.detail(id)).get("acCount"));
        var official = request(a);
        Long job = id(library.submit(id,item,official));
        finish(job);
        assertEquals(job,id(library.submit(id,item,official)));
        assertEquals(1,data(library.detail(id)).get("acCount"));
        assertEquals(false,data(student.performance(job)).get("comparable"));
        var summary = first(library.list(null,null,1),"records");
        assertEquals(1,summary.get("acCount"));
        assertEquals(2L,summary.get("total"));
        assertEquals(true,summary.get("joined"));
        assertEquals(1L,summary.get("participants"));
        assertEquals(2L,data(library.history(id,true,item,"java","AC",1)).get("total"));
        assertEquals("synthetic fixture",data(library.source(id,job)).get("code"));
        assertEquals(data(library.source(id,job)),data(editor.code(id,job)));
        assertEquals(2L,data(editor.history(id,null,null,null,1)).get("total"));
        assertEquals(1,first(library.ranking(id,1,false),"records").get("acCount"));
        assertEquals(0,data(editor.ranking(id,1,true)).get("total"));
        assertEquals(List.of(),student.history(a,1).getData());
        login.when(StpUtil::getLoginIdAsLong).thenReturn(43L);
        assertEquals(false,first(library.history(id,false,null,null,null,1),"records").get("canViewCode"));
        library.join(id);
        library.join(id);
        assertEquals(true,first(library.history(id,false,null,null,null,1),"records").get("canViewCode"));
        assertEquals("synthetic fixture",data(library.source(id,job)).get("code"));
        assertThrows(BusinessException.class,() -> library.source(id,sample));
        login.when(StpUtil::getLoginIdAsLong).thenReturn(USER);
        assertThrows(BusinessException.class,() -> editor.participants(id,action));
        action.setUserId(USER);
        action.setDisqualified(true);
        action.setReason("本地测试");
        editor.participants(id,action);
        assertEquals(true,first(library.list(null,null,1),"records").get("disqualified"));
        var ranked = (List<?>)data(editor.ranking(id,1,false)).get("records");
        assertNull(((Map<?,?>)ranked.getLast()).get("rank"));
        assertThrows(BusinessException.class,() -> library.submit(id,item,request(a)));
        action.setDisqualified(false);
        editor.participants(id,action);
        assertThrows(BusinessException.class,() -> editor.rejudge(id,sample,action));
        editor.rejudge(id,job,action);
        assertEquals("QUEUED",data(student.submission(job)).get("status"));
        assertThrows(BusinessException.class,() -> editor.rejudge(id,job,action));
        assertEquals(0,first(library.list(null,null,1),"records").get("acCount"));
        finish(job);
        editor.cancel(id,item,action);
        assertEquals(0,first(library.list(null,null,1),"records").get("acCount"));
        assertEquals(1L,data(library.detail(id)).get("total"));
        assertThrows(BusinessException.class,() -> library.problem(id,item));
        assertFalse(((List<?>)data(editor.detail(id)).get("audit")).isEmpty());
        action.setStatus("ARCHIVED");
        editor.status(id,action);
        assertEquals(false,data(library.detail(id)).get("canSubmit"));
    }

    @Test
    void contestLocksInputsAfterStartAndEnforcesSubmissionWindow() {
        Long a = published("race");
        long now = System.currentTimeMillis();
        var draft = set(a);
        draft.setMode("CONTEST");
        draft.setStartsAt(now+100_000);
        draft.setEndsAt(now+200_000);
        Long id = id(editor.create(draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        assertEquals(List.of(),data(library.detail(id)).get("items"));
        Long item = (Long)first(editor.detail(id),"items").get("id");
        assertEquals(0,data(library.history(id,false,null,null,null,1)).get("total"));
        assertThrows(BusinessException.class,() -> library.join(999L));
        assertThrows(BusinessException.class,() -> library.detail(999L));
        assertThrows(BusinessException.class,() -> library.problem(id,item));
        assertThrows(BusinessException.class,() -> editor.extend(id,action));
        assertThrows(BusinessException.class,() -> editor.publicCode(id,action));
        action.setReason("比赛延期");
        action.setEndsAt(now+300_000);
        editor.extend(id,action);
        assertEquals(now+300_000,data(library.detail(id)).get("endsAt"));
        library.join(id);
        db.update("UPDATE oj_problem_set SET starts_at=? WHERE id=?",now-1000,id);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(43L);
        assertThrows(BusinessException.class,() -> library.join(id));
        assertThrows(BusinessException.class,() -> library.submit(id,item,request(a)));
        login.when(StpUtil::getLoginIdAsLong).thenReturn(USER);
        draft.setStartsAt(now-1000);
        draft.setEndsAt(now+300_000);
        draft.setRevision(3L);
        draft.setDescription("更新说明");
        assertEquals("更新说明",data(editor.update(id,draft)).get("description"));
        draft.setRevision(4L);
        draft.setLanguages(List.of("java"));
        assertThrows(BusinessException.class,() -> editor.update(id,draft));
        Long job = id(library.submit(id,item,request(a)));
        finish(job);
        assertEquals(1,first(library.list(null,null,1),"records").get("acCount"));
        db.update("UPDATE oj_submission SET accepted_at=? WHERE id=?",now+300_000,job);
        assertEquals(0,first(library.list(null,null,1),"records").get("acCount"));
        assertEquals(0,data(library.detail(id)).get("acCount"));
        action.setPublicCode(true);
        assertThrows(BusinessException.class,() -> editor.publicCode(id,action));
        db.update("UPDATE oj_problem_set SET ends_at=? WHERE id=?",now-1,id);
        editor.publicCode(id,action);
        assertEquals(true,data(library.detail(id)).get("publicCode"));
        assertThrows(BusinessException.class,() -> library.submit(id,item,request(a)));
    }

    @Test
    void editingAPublishedPracticeSetRetainsExistingSnapshotsAndRemovesOmittedProblems() {
        Long a = published("alpha"), b = published("beta");
        var draft = set(a,b);
        Long id = id(editor.create(draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        draft.setRevision(2L);
        draft.getItems().removeLast();
        draft.setName("更新");
        var edited = data(editor.update(id,draft));
        assertEquals(1L,edited.get("total"));
        assertEquals("更新",edited.get("name"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM oj_problem_set_item WHERE active=FALSE",Integer.class));
        assertThrows(BusinessException.class,() -> editor.create(set(a,a)));
        assertThrows(BusinessException.class,() -> editor.create(set()));
        var invalid = set(a);
        invalid.setAccessType("WHITELIST");
        assertThrows(BusinessException.class,() -> editor.create(invalid));
        invalid.setStudents(List.of("student"));
        invalid.setLanguages(List.of("invalid"));
        assertThrows(BusinessException.class,() -> editor.create(invalid));
    }

    /** Keep the worker synchronous so assertions observe the exact result of a single poll. */
    private void simulatedWorkers() {
        var fixture = new JudgerNodesTest();
        fixture.setup();
        fixture.node(1,1);
        fixture.node(2,1);
        fixture.pool.shutdown();
        when(nodes.acquire(anySet())).thenAnswer(call -> fixture.pool.acquire(call.getArgument(0)));
        oj.shutdown();
        var worker = mock(ExecutorService.class);
        when(worker.submit(any(Runnable.class))).thenAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        });
        ReflectionTestUtils.setField(oj,"worker",worker);
    }

    @Test
    void simulatedValidationAndJudgingUseExpectedTestsAndRetainAcceptedHistory() {
        simulatedWorkers();
        var pack = pack("work");
        for (int i = 0; i < 8; i++) pack.getCases().add(pack.getCases().getLast());
        Long p = id(admin.create(pack));
        Long validation = id(admin.validate(p));
        when(engine.judge(any(),any(),any(),any(),any(),eq(false),eq(3),any())).thenAnswer(call -> {
            var result = new JudgeResult();
            result.setPassedCases(30);
            call.<Consumer<Integer>>getArgument(7).accept(10);
            return result;
        });
        oj.poll();
        assertEquals("AC",data(admin.job(validation)).get("status"));
        assertEquals(300,data(admin.job(validation)).get("passedCases"));
        assertEquals(true,data(admin.detail(p)).get("validated"));
        admin.status(p,Map.of("status","PUBLISHED"));
        var request = request(p);
        var actual = new ArrayList<List<ProblemPack.TestCase>>();
        when(engine.judge(any(),any(),any(),any(),any(),anyBoolean(),eq(1),any(),any()))
                .thenThrow(new NodeUnavailableException()).thenAnswer(call -> {
                    List<ProblemPack.TestCase> cases = call.getArgument(4);
                    actual.add(cases);
                    var result = new JudgeResult();
                    result.setPassedCases(cases.size());
                    call.<Consumer<Integer>>getArgument(7).accept(cases.size());
                    call.<Consumer<JudgeStage>>getArgument(8).accept(new JudgeStage("CHECKED",1,1,1,cases.size(),"AC"));
                    return result;
                });
        Long job = id(student.submit(request));
        oj.poll();
        assertEquals(10,actual.getFirst().size());
        assertEquals(2,data(student.submission(job)).get("attempt"));
        assertEquals(true,db.queryForObject("SELECT ever_accepted FROM oj_submission WHERE id=?",Boolean.class,job));
        Long run = id(student.run(request));
        oj.poll();
        assertEquals(1,data(student.submission(run)).get("totalCases"));
        assertTrue(actual.getLast().getFirst().isSample());
        request.setInput("custom");
        Long custom = id(student.run(request));
        oj.poll();
        assertEquals("AC",data(student.submission(custom)).get("status"));
        assertEquals("custom",actual.getLast().getFirst().getInput());
        assertNull(actual.getLast().getFirst().getExpectedOutput());
        var failed = new JudgeResult();
        failed.setVerdict("WA");
        doReturn(failed).when(engine).judge(any(),any(),any(),any(),any(),eq(false),eq(3),any());
        Long retry = id(admin.validate(p));
        oj.poll();
        assertEquals("VALIDATION_FAILED",data(admin.job(retry)).get("status"));
    }

    @Test
    void recoveryAndResourceFailuresKeepJobsInConsistentStates() {
        Long p = published("restart");
        Long job = id(student.submit(request(p)));
        db.update("UPDATE oj_submission SET status='RUNNING' WHERE id=?",job);
        db.update("UPDATE oj_problem SET sort_order=NULL WHERE id=?",p);
        oj.initialize();
        assertEquals(0L,oj.requireProblem(p).getSortOrder());
        assertEquals("QUEUED",data(student.submission(job)).get("status"));
        when(nodes.overview()).thenReturn(Map.of("capacity",0));
        oj.poll();
        assertEquals("SYSTEM_ERROR",data(student.submission(job)).get("status"));
        assertThrows(BusinessException.class,() -> oj.rejudge(session.getMapper(OjSubmissionMapper.class).selectById(job),"retry"));
        when(nodes.freeSlots()).thenReturn(0);
        assertThrows(BusinessException.class,() -> student.submit(request(p)));
        when(nodes.freeSlots()).thenReturn(2);
        simulatedWorkers();
        var invalid = request(p);
        invalid.setLanguage("none");
        assertThrows(BusinessException.class,() -> student.run(invalid));
        Long unavailable = id(student.submit(request(p)));
        when(engine.judge(any(),any(),any(),any(),any(),anyBoolean(),anyInt(),any(),any()))
                .thenThrow(new NodeUnavailableException());
        oj.poll();
        assertEquals("SYSTEM_ERROR",data(student.submission(unavailable)).get("status"));
        assertEquals(2,data(student.submission(unavailable)).get("attempt"));
        Long badSnapshot = id(student.submit(request(p)));
        db.update("UPDATE oj_submission SET snapshot_json='{}' WHERE id=?",badSnapshot);
        oj.poll();
        assertEquals("SYSTEM_ERROR",data(student.submission(badSnapshot)).get("status"));
        config.setEnabled(false);
        assertThrows(BusinessException.class,() -> student.run(request(p)));
        assertThrows(BusinessException.class,() -> admin.validate(p));
    }

    @Test
    void validationRejectsInvalidPacksAndInconsistentSetEdits() {
        var example = pack("special");
        example.setChecker("SPECIAL_JUDGE");
        assertThrows(BusinessException.class,() -> admin.create(example));
        example.setCheckerSource("fixture");
        example.getCases().getFirst().setInput("x".repeat(530000));
        assertThrows(BusinessException.class,() -> admin.create(example));
        example.getCases().getFirst().setInput("1");
        example.setTags(List.of("a".repeat(51)));
        assertThrows(BusinessException.class,() -> admin.create(example));
        example.setTags(List.of("valid"));
        example.getProfiles().remove("java");
        assertThrows(BusinessException.class,() -> admin.create(example));
        var language = oj.languageList(true).getFirst();
        language.setTimeLimitMs(0);
        assertThrows(BusinessException.class,() -> admin.languages(List.of(language)));
        Long problem = published("only-functions");
        var draft = set(problem);
        draft.getItems().getFirst().setModes(List.of("FUNCTION"));
        Long id = id(editor.create(draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        var item = (Long)first(library.detail(id),"items").get("id");
        assertEquals("FUNCTION",data(library.problem(id,item)).get("defaultMode"));
        assertThrows(BusinessException.class,() -> library.problem(id,999L));
        var request = request(problem);
        assertThrows(BusinessException.class,() -> library.submit(id,item,request));
        request.setLanguage("invalid");
        request.setMode("FUNCTION");
        assertThrows(BusinessException.class,() -> library.submit(id,item,request));
        draft.setRevision(2L);
        draft.setMode("CONTEST");
        assertThrows(BusinessException.class,() -> editor.update(id,draft));
        config.setRuntimeId("changed");
        assertThrows(BusinessException.class,() -> library.submit(id,item,request));
        assertThrows(BusinessException.class,() -> editor.create(set(problem)));
        assertThrows(BusinessException.class,() -> oj.requireProblem(999L));
    }

    @Test
    void rankingTiesAreStableAndExistingSubmissionsProtectTheSetMode() {
        Long a = published("ranking");
        var draft = set(a);
        Long id = id(editor.create(draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        Long item = (Long)first(library.detail(id),"items").get("id");
        library.join(id);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(43L);
        library.join(id);
        var before = (List<?>)data(library.ranking(id,1,false)).get("records");
        assertEquals(1,((Map<?,?>)before.getLast()).get("rank"));
        Long second = id(library.submit(id,item,request(a)));
        login.when(StpUtil::getLoginIdAsLong).thenReturn(USER);
        Long first = id(library.submit(id,item,request(a)));
        finish(first);
        finish(second);
        db.update("UPDATE oj_submission SET accepted_at=12345");
        var ranking = (List<?>)data(library.ranking(id,1,true)).get("records");
        assertEquals(2,ranking.size());
        assertEquals(USER,((Map<?,?>)ranking.getFirst()).get("userId"));
        assertEquals(1,((Map<?,?>)ranking.getLast()).get("rank"));
        draft.setRevision(2L);
        draft.setMode("CONTEST");
        assertThrows(BusinessException.class,() -> editor.update(id,draft));
        action.setStatus("ARCHIVED");
        editor.status(id,action);
        assertThrows(BusinessException.class,() -> library.submit(id,item,request(a)));
    }

    @Test
    void queuedPracticeJobWaitsForCapacityThenExpiresAndCanBeRecovered() {
        Long a = published("wait");
        Long id = id(editor.create(set(a)));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        Long item = (Long)first(library.detail(id),"items").get("id");
        Long job = id(library.submit(id,item,request(a)));
        when(nodes.overview()).thenReturn(Map.of("capacity",0));
        config.setOfflineWaitMs(60_000);
        oj.poll();
        assertEquals("QUEUED",data(student.submission(job)).get("status"));
        db.update("UPDATE oj_submission SET accepted_at=1 WHERE id=?",job);
        oj.poll();
        assertEquals("SYSTEM_ERROR",data(student.submission(job)).get("status"));
        db.update("UPDATE oj_submission SET status='RUNNING' WHERE id=?",job);
        oj.recoverOrphans();
        assertEquals("QUEUED",data(student.submission(job)).get("status"));
        assertThrows(BusinessException.class,() -> oj.read("incomplete",Map.class));
        assertThrows(BusinessException.class,() -> oj.write(new Object()));
    }

    @Test
    void staleWritesReportConflictsAndDoNotReplaceTheLatestProblem() {
        Long id = published("racing-edit");
        var mapper = spy(session.getMapper(OjProblemMapper.class));
        ReflectionTestUtils.setField(oj,"problems",mapper);
        doReturn(0).when(mapper).update(nullable(OjProblem.class),any());
        assertEquals(409,assertThrows(BusinessException.class,() -> oj.save(id,pack("renamed"),1L)).getCode());
        assertEquals(409,assertThrows(BusinessException.class,() -> oj.status(id,"DRAFT")).getCode());
        assertEquals(409,assertThrows(BusinessException.class,() -> oj.validate(id,USER)).getCode());
        assertEquals("racing-edit",oj.requireProblem(id).getSlug());
        assertEquals("PUBLISHED",oj.requireProblem(id).getStatus());
    }

    @Test
    void invalidTemplateLanguageAndSetOptionsAreRejectedBeforePublication() {
        var invalid = pack("invalid-pack");
        invalid.setModes(List.of("UNSUPPORTED"));
        assertThrows(BusinessException.class,() -> admin.create(invalid));
        invalid.setModes(List.of("STDIO"));
        invalid.getProfiles().get("c").setStarterStdio("");
        assertThrows(BusinessException.class,() -> admin.create(invalid));
        invalid.getProfiles().get("c").setStarterStdio("template");
        invalid.getReferences().put("c",Map.of());
        assertThrows(BusinessException.class,() -> admin.create(invalid));
        var language = oj.languageList(true).getFirst();
        language.setEnabled(null);
        assertThrows(BusinessException.class,() -> admin.languages(List.of(language)));
        assertThrows(BusinessException.class,() -> admin.languages(Collections.singletonList(null)));
        Long a = published("fresh");
        var draft = set(a);
        draft.setStudents(List.of("bad student id"));
        assertThrows(BusinessException.class,() -> editor.create(draft));
        draft.setStudents(List.of());
        draft.setMode("CONTEST");
        long now = System.currentTimeMillis();
        draft.setStartsAt(now+300_000);
        draft.setEndsAt(now+400_000);
        Long id = id(editor.create(draft));
        var action = new ProblemSetActionRequest();
        action.setStatus("PUBLISHED");
        editor.status(id,action);
        draft.setRevision(2L);
        draft.setStartsAt(now-1);
        assertThrows(BusinessException.class,() -> editor.update(id,draft));
        action.setStatus("ARCHIVED");
        editor.status(id,action);
        action.setStatus("PUBLISHED");
        assertThrows(BusinessException.class,() -> editor.status(id,action));
        assertEquals("ARCHIVED",data(editor.detail(id)).get("status"));
    }
}
