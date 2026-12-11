package com.sap.service.mail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.common.BusinessException;
import com.sap.service.EmailService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MailRecoveryWorkflowTest {
    private final EmailService smtp = mock(EmailService.class);
    private MailStore store;
    private MailQueue queue;
    private JdbcTemplate db;
    private static final String RECIPIENT = "test@example.org";

    @BeforeEach
    void setUp() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(ds);
        store = new MailStore(db, new DataSourceTransactionManager(ds));
        store.init();
        db.execute("CREATE TABLE sys_email_template(id BIGINT PRIMARY KEY,template_key VARCHAR(80),deleted INT)");
        queue = new MailQueue(store, smtp, new ObjectMapper());
        ReflectionTestUtils.setField(queue, "key", "local-test-key-0123456789");
    }

    @AfterEach
    void close() {
        queue.stop();
        db.execute("SHUTDOWN");
    }

    @Test
    void incompleteWelcomeTemplateOrMissingRecipientVariablesLeaveNoJobs() {
        var hook = MailHook.ACCOUNT_REGISTERED;
        Map<String, Object> template = Map.of("subject", "欢迎 {{name}}", "htmlContent", "{{associationIntro}}", "enabled", true);
        when(smtp.getTemplate(1L)).thenReturn(template);
        assertThrows(BusinessException.class, () -> queue.bind(hook, 1L, Map.of(), 3L));
        queue.bind(hook, 1L, Map.of("associationIntro", "软件协会"), 3L);
        queue.validateBoundTemplate(1L, template);
        assertThrows(BusinessException.class, () -> queue.validateBoundTemplate(1L, Map.of("subject", "欢迎", "htmlContent", "正文")));
        assertThrows(BusinessException.class, () -> queue.enqueue(hook, 4L, RECIPIENT, Map.of(), "notice-1", null));
        assertThrows(BusinessException.class, () -> queue.enqueue(hook, 4L, RECIPIENT, Map.of("name", " "), "notice-2", null));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM sys_mail_queue", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM sys_mail_dedup", Integer.class));
        verify(smtp, never()).deliver(any(), any(), any());
    }

    @Test
    void expiredNotificationIsNotSentTwiceAndTheNextWelcomeWaitsForCooldown() {
        String id = queue.enqueueTest(RECIPIENT, "欢迎", "正文", 9L);
        db.update("UPDATE sys_mail_queue SET event_key='MEMBER_JOINED',state='SENDING',owner='old',lease_until=1 WHERE id=?", id);
        String second = queue.enqueueTest(RECIPIENT, "欢迎第二位", "正文", 9L);
        db.update("UPDATE sys_mail_queue SET event_key='ACCOUNT_REGISTERED' WHERE id=?", second);
        assertNull(queue.claim());
        assertEquals("UNKNOWN", db.queryForObject("SELECT status FROM sys_mail_failed WHERE id=?", String.class, id));
        assertEquals("PENDING", db.queryForObject("SELECT state FROM sys_mail_queue WHERE id=?", String.class, second));
        assertTrue(db.queryForObject("SELECT next_at FROM sys_mail_worker", Long.class) > System.currentTimeMillis());
        db.update("UPDATE sys_mail_worker SET next_at=0");
        assertEquals(second, queue.claim().get("id"));
        verify(smtp, never()).deliver(any(), any(), any());
    }

    @Test
    void recoversRejectedWorkAndResumesSendingAfterSchedulerError() throws Exception {
        String id = queue.enqueueTest(RECIPIENT, "恢复测试", "正文", 9L);
        queue.stop();
        ExecutorService rejecting = mock(ExecutorService.class);
        doThrow(new RejectedExecutionException("shutting down")).when(rejecting).execute(any());
        when(rejecting.awaitTermination(anyLong(), any())).thenReturn(true);
        queue = new MailQueue(store, smtp, new ObjectMapper());
        ReflectionTestUtils.setField(queue, "senders", rejecting);
        when(smtp.sendingEnabled()).thenThrow(new IllegalStateException("settings unavailable")).thenReturn(true);
        queue.recover();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(smtp, atLeastOnce()).sendingEnabled());
        queue.recover();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            verify(rejecting).execute(any());
            assertEquals("PENDING", db.queryForObject("SELECT state FROM sys_mail_queue WHERE id=?", String.class, id));
        });
        verify(smtp, never()).deliver(any(), any(), any());
        queue.stop();
        queue = new MailQueue(store, smtp, new ObjectMapper());
        ReflectionTestUtils.setField(queue, "key", "local-test-key-0123456789");
        queue.recover();
        await().atMost(Duration.ofSeconds(5)).until(() ->
                db.queryForObject("SELECT COUNT(*) FROM sys_mail_queue", Integer.class) == 0);
        verify(smtp).deliver(RECIPIENT, "恢复测试", "正文");
    }

    @Test
    void acceptedMailWithFailedReceiptPersistenceIsHeldForManualReview() {
        String id = queue.enqueueTest(RECIPIENT, "记录失败", "正文", 9L);
        queue.stop();
        queue = new MailQueue(store, smtp, new ObjectMapper()) {
            @Override void finish(Map<String, Object> job, String result, String error) {
                throw new IllegalStateException("storage unavailable");
            }
        };
        ReflectionTestUtils.setField(queue, "key", "local-test-key-0123456789");
        when(smtp.sendingEnabled()).thenReturn(true);
        queue.recover();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(smtp).deliver(RECIPIENT, "记录失败", "正文"));
        queue.stop();
        assertEquals("SENDING", db.queryForObject("SELECT state FROM sys_mail_queue WHERE id=?", String.class, id));
        db.update("UPDATE sys_mail_queue SET lease_until=1 WHERE id=?", id);
        assertNull(queue.claim());
        assertEquals("UNKNOWN", db.queryForObject("SELECT status FROM sys_mail_failed WHERE id=?", String.class, id));
        verify(smtp).deliver(RECIPIENT, "记录失败", "正文");
    }

    @Test
    void failedDeliveryActionsValidateTheSelectionAndLeaveAuditRowsIntact() {
        String id = queue.enqueueTest(RECIPIENT, "测试", "正文", 9L);
        queue.finish(queue.claim(), "FAILED", "offline");
        assertThrows(BusinessException.class, () -> queue.failedAction(List.of(), "retry", 7L));
        assertThrows(BusinessException.class, () -> queue.failedAction(List.of(id), "unknown", 7L));
        assertThrows(BusinessException.class, () -> queue.failedDetail("missing"));
        assertThrows(BusinessException.class, () -> queue.history(999L, 1, 10));
        assertEquals("FAILED", db.queryForObject("SELECT status FROM sys_mail_failed WHERE id=?", String.class, id));
        store.audit(null, "MEMBER_JOINED", null, null, "UNBOUND", "测试", 9L);
        Long log = db.queryForObject("SELECT id FROM sys_mail_log WHERE status='UNBOUND'", Long.class);
        assertEquals(1, queue.history(log, 1, 10).get("total"));
        assertThrows(BusinessException.class, () -> queue.bind(MailHook.MEMBER_JOINED, null, Map.of("fixed", "bad"), 9L));
    }

    @Test
    void membershipNotificationRecordsTheApprovingOperator() {
        var users = mock(com.sap.mapper.UserMapper.class);
        var member = new com.sap.entity.User();
        member.setId(15L);
        member.setName("同学");
        member.setQq("1234567");
        var operator = new com.sap.entity.User();
        operator.setId(3L);
        operator.setName("审批人");
        when(users.selectById(15L)).thenReturn(member);
        when(users.selectById(3L)).thenReturn(operator);
        var hooks = new EmailBusinessHooks(queue, store, users);
        try (var login = mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            login.when(cn.dev33.satoken.stp.StpUtil::getLoginIdDefaultNull).thenReturn(3L);
            hooks.memberJoined(15L);
        }
        var row = db.queryForMap("SELECT * FROM sys_mail_log WHERE event_key='MEMBER_JOINED'");
        assertEquals(3L, row.get("actor_id"));
        assertTrue(row.get("context_json").toString().contains("审批人"));
        assertEquals("SKIPPED", row.get("status"));
    }

    @Test
    void followUpToLegacyLogKeepsItsSourceAndUnserializableContextRollsBack() {
        store.audit("old-1", "MEMBER_JOINED", RECIPIENT, "欢迎", "QUEUED", "历史记录", 2L);
        db.update("UPDATE sys_mail_log SET context_json=NULL WHERE message_id='old-1'");
        store.audit("old-1", "MEMBER_JOINED", RECIPIENT, "欢迎", "SUCCESS", "已接收", null);
        var log = store.enrich(db.queryForList("SELECT * FROM sys_mail_log WHERE status='SUCCESS'"));
        assertEquals("legacy", ((Map<?, ?>) log.getFirst().get("context")).get("source"));
        assertThrows(IllegalArgumentException.class, () -> store.audit("bad-1", "MEMBER_JOINED", RECIPIENT,
                "欢迎", "QUEUED", "错误格式", 2L, Map.of("unsupported", new Object())));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM sys_mail_log WHERE message_id='bad-1'", Integer.class));
    }

    @Test
    void invalidDefaultsDoNotReplaceExistingTemplateBindings() {
        var hook = MailHook.ACCOUNT_REGISTERED;
        queue.bind(hook, null, Map.of("associationIntro", "协会介绍"), 8L);
        assertThrows(BusinessException.class, () -> queue.bind(hook, null, Map.of("associationIntro", new Object()), 8L));
        assertTrue(db.queryForObject("SELECT defaults_json FROM sys_mail_binding", String.class).contains("协会介绍"));
        db.update("UPDATE sys_mail_binding SET defaults_json='broken'");
        assertThrows(BusinessException.class, queue::bindings);
    }

    @Test
    void oldAuditRowsRemainReadableEvenWhenTheirSnapshotIsMissingOrMalformed() {
        var bound = new HashMap<String, Object>(Map.of("event_key", "MEMBER_JOINED", "status", "BOUND", "context_json", "old"));
        var unbound = new HashMap<String, Object>(Map.of("event_key", "MEMBER_JOINED", "status", "UNBOUND"));
        var result = store.enrich(List.of(bound, unbound));
        var first = (Map<?, ?>) result.getFirst().get("context");
        var second = (Map<?, ?>) result.getLast().get("context");
        assertEquals("legacy", first.get("source"));
        assertEquals(MailHook.MEMBER_JOINED.title, first.get("eventTitle"));
        assertTrue(first.get("reason").toString().contains("配置"));
        assertTrue(second.get("reason").toString().contains("解除"));
    }
}
