package e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.SapApplication;
import com.sap.service.judger.OjSnapshotService;
import com.sap.service.CosService;
import com.sap.service.EmailService;
import com.sap.service.SettingService;
import com.sap.service.StudyService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import com.sap.util.PasswordUtil;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class StudyBrowserBackend {
    public static void main(String[] args) {
        String disabledEndpoint = "http://127.0.0.1:1";
        // Pin isolation settings above environment defaults and never load a developer's application-dev.yml.
        new SpringApplication(SapApplication.class, Fixtures.class, FixtureEndpoints.class).run(
                "--spring.config.location=classpath:/application.yml",
                "--spring.profiles.active=study-browser",
                "--server.address=127.0.0.1",
                "--server.port=18081",
                "--study.publish.initial-delay=86400000",
                "--spring.datasource.url=jdbc:h2:mem:study_browser;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=",
                "--spring.jpa.hibernate.ddl-auto=create-drop",
                "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
                "--spring.autoconfigure.exclude=cn.dev33.satoken.dao.SaTokenDaoRedisJackson",
                "--mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl",
                "--spring.data.redis.url=redis://127.0.0.1:1",
                "--app.ratelimit.use-redis=false",
                "--app.bootstrap.admin-student-id=",
                "--app.bootstrap.admin-password=",
                "--judger.enabled=false",
                "--logging.file.path=target/study-browser-logs",
                "--app.download.cache-dir=target/study-browser-downloads",
                "--jw.aes-key=" + UUID.randomUUID(),
                "--jw.webvpn-base=" + disabledEndpoint,
                "--jw.webvpn-cas-base=" + disabledEndpoint,
                "--jw.webvpn-portal-base=" + disabledEndpoint,
                "--jw.webvpn-jwgl-base=" + disabledEndpoint,
                "--jw.webvpn-quality-base=" + disabledEndpoint,
                "--jw.webvpn-callback-url=" + disabledEndpoint,
                "--jw.cas-base=" + disabledEndpoint,
                "--jw.jwgl-base=" + disabledEndpoint,
                "--jw.quality-base=" + disabledEndpoint,
                "--jw.ocr-url=" + disabledEndpoint);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fixtures {
        @Bean
        AtomicReference<Instant> studyTime() {
            return new AtomicReference<>(Instant.parse("2035-01-01T08:59:59Z"));
        }

        @Bean
        Clock studyClock(AtomicReference<Instant> studyTime) {
            Clock clock = mock(Clock.class);
            when(clock.getZone()).thenReturn(ZoneOffset.UTC);
            when(clock.instant()).thenAnswer(call -> studyTime.get());
            return clock;
        }

        @Bean
        ApplicationRunner seedStudyBrowserData(DataSource dataSource, JdbcTemplate db, SettingService settings,
                                               OjSnapshotService snapshots) {
            return args -> {
                String grade = settings.getCurrentGrade();
                String password = PasswordUtil.encode("study-browser-only");
                insertAccount(db, 501, "study-e2e-admin", "回归管理员", grade, password, 2);
                insertAccount(db, 502, "study-e2e-student", "回归学生", grade, password, 3);
                insertAccount(db, 503, "study-e2e-peer", "回归同组成员", grade, password, 3);
                insertAccount(db, 504, "study-e2e-leader-a", "回归负责人甲", grade, password, 3);
                insertAccount(db, 505, "study-e2e-leader-b", "回归负责人乙", grade, password, 3);
                insertAccount(db, 506, "study-e2e-progress", "回归进度学生", grade, password, 3);
                insertAccount(db, 507, "study-e2e-unassigned", "回归未分配学生", grade, password, 3);
                db.update("""
                        INSERT INTO study_activity(id,grade,seq_num,current_week,active_week,title,status,deleted,created_at)
                        VALUES (501,?,1,6,1,'浏览器回归学习活动',1,0,CURRENT_TIMESTAMP)
                        """, grade);
                var seed = new ResourceDatabasePopulator(new ClassPathResource("e2e/study-browser.sql"));
                seed.setSqlScriptEncoding("UTF-8");
                seed.execute(dataSource);
                // Finish snapshot migration before a scheduled batch can change the submission digests.
                String pending = "SELECT COUNT(*) FROM oj_submission WHERE snapshot_key IS NULL";
                int remaining = db.queryForObject(pending, Integer.class);
                while (remaining > 0) {
                    snapshots.compactHistory();
                    int next = db.queryForObject(pending, Integer.class);
                    if (next >= remaining) throw new IllegalStateException("Seed snapshot migration stalled");
                    remaining = next;
                }
            };
        }

        @Bean
        @Primary
        EmailService suppressedEmail() {
            return mock(EmailService.class);
        }

        @Bean
        @Primary
        CosService inMemoryObjectStorage() {
            var objects = new ConcurrentHashMap<String, byte[]>();
            objects.put("https://study-fixtures.invalid/uploads/legacy.md",
                    "# 历史附件内容".getBytes(StandardCharsets.UTF_8));
            CosService storage = mock(CosService.class);
            when(storage.isConfigured()).thenReturn(true);
            when(storage.upload(any(MultipartFile.class))).thenAnswer(call -> {
                MultipartFile file = call.getArgument(0);
                String url = "https://study-fixtures.invalid/uploads/" + UUID.randomUUID() + ".md";
                objects.put(url, file.getBytes());
                return Map.of("url", url, "originalName", file.getOriginalFilename());
            });
            when(storage.readUploadObject(anyString(), anyLong())).thenAnswer(call -> {
                byte[] bytes = objects.get(call.<String>getArgument(0));
                if (bytes == null || bytes.length > call.<Long>getArgument(1)) {
                    throw new IllegalArgumentException("Fixture attachment unavailable or too large");
                }
                return bytes;
            });
            return storage;
        }

        private static void insertAccount(JdbcTemplate db, long id, String account, String name,
                                          String grade, String password, int role) {
            db.update("""
                    INSERT INTO sys_user(id,student_id,name,nickname,grade,password,qq,status,deleted)
                    VALUES (?,?,?,?,?,?,?,1,0)
                    """, id, account, name, name, grade, password, Long.toString(10000 + id));
            db.update("INSERT INTO sys_user_role(user_id,role_code) VALUES (?,?)", id, role);
        }
    }

    @RestController
    static class FixtureEndpoints {
        private final ApplicationAvailability availability;

        private final JdbcTemplate db;

        private final StudyService study;
        private final AtomicReference<Instant> studyTime;

        FixtureEndpoints(ApplicationAvailability availability, JdbcTemplate db, StudyService study,
                         AtomicReference<Instant> studyTime) {
            this.availability = availability;
            this.db = db;
            this.study = study;
            this.studyTime = studyTime;
        }

        @PostMapping("/__study-e2e/start-schedule")
        void startSchedule() {
            db.update("""
                    INSERT INTO study_activity(id,grade,seq_num,current_week,active_week,title,status,deleted,created_at)
                    SELECT 530,grade,2,2,2,'跨周回归活动',1,0,CURRENT_TIMESTAMP FROM study_activity WHERE id=501
                    """);
            db.update("""
                    INSERT INTO study_member(activity_id,week,user_id,deleted,created_at) VALUES
                    (530,1,502,0,CURRENT_TIMESTAMP),(530,1,507,0,CURRENT_TIMESTAMP),
                    (530,2,502,0,CURRENT_TIMESTAMP),(530,2,503,0,CURRENT_TIMESTAMP)
                    """);
            db.update("""
                    INSERT INTO study_material(activity_id,week,file_type,user_id,title,file_name,file_url,created_at)
                    VALUES (530,7,1,501,'旧排期','legacy.md','https://study-fixtures.invalid/uploads/legacy.md',CURRENT_TIMESTAMP)
                    """);
        }

        @PostMapping("/__study-e2e/tick")
        int tick(@RequestParam(defaultValue = "false") boolean due) {
            if (due) studyTime.set(Instant.parse("2035-01-01T09:00:00Z"));
            return study.processScheduledPublish();
        }

        @PostMapping("/__study-e2e/second-set/{state}")
        ResponseEntity<Void> changeSecondSet(@PathVariable String state) {
            if (!List.of("PUBLIC", "ARCHIVED", "WHITELIST").contains(state)) {
                return ResponseEntity.badRequest().build();
            }
            int changed = db.update("UPDATE oj_problem_set SET status=?, access_type=? WHERE id=506",
                    state.equals("ARCHIVED") ? "ARCHIVED" : "PUBLISHED",
                    state.equals("WHITELIST") ? "WHITELIST" : "PUBLIC");
            return changed == 1 ? ResponseEntity.noContent().build() : ResponseEntity.status(409).build();
        }

        // Compare all columns, including source and judge results, without exposing them to the browser.
        @GetMapping("/__study-e2e/submission-digests")
        List<String> submissionDigests() throws Exception {
            var digest = MessageDigest.getInstance("SHA-256");
            var json = new ObjectMapper();
            var hashes = new ArrayList<String>();
            for (var row : db.queryForList("SELECT * FROM oj_submission ORDER BY id")) {
                hashes.add(HexFormat.of().formatHex(digest.digest(json.writeValueAsBytes(row))));
            }
            return hashes;
        }

        // Replay a completed rejudge for the single seeded WA. No judge node is started.
        @PostMapping("/__study-e2e/replay-rejudge")
        ResponseEntity<Void> replayRejudge() {
            int changed = db.update("""
                    UPDATE oj_submission
                    SET status='AC', result_version=2, ever_accepted=TRUE, finished_at=CURRENT_TIMESTAMP,
                        result_json='{"verdict":"AC"}'
                    WHERE id=5113 AND status='WA' AND result_version=1
                    """);
            return changed == 1 ? ResponseEntity.noContent().build() : ResponseEntity.status(409).build();
        }

        @GetMapping("/__study-e2e/ready")
        ResponseEntity<Void> status() {
            if (availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC) {
                return ResponseEntity.ok().build();
            }
            return ResponseEntity.status(503).build();
        }
    }
}
