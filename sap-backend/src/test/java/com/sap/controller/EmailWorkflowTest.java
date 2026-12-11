package com.sap.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.dto.EmailTemplateDTO;
import com.sap.entity.EmailTemplate;
import com.sap.entity.Setting;
import com.sap.mapper.EmailTemplateMapper;
import com.sap.service.EmailService;
import com.sap.service.SettingService;
import com.sap.service.mail.MailHook;
import com.sap.service.mail.MailQueue;
import com.sap.service.mail.MailStore;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmailWorkflowTest {
    private final Map<String, String> settings = new HashMap<>();
    private final EmailTemplateMapper templates = mock(EmailTemplateMapper.class);
    private final MailStore store = mock(MailStore.class);
    private final MailQueue queue = mock(MailQueue.class);
    private EmailController controller;
    private EmailService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        var config = mock(SettingService.class);
        when(config.getValue(anyString())).thenAnswer(call -> settings.get(call.getArgument(0)));
        doAnswer(call -> {
            Setting setting = call.getArgument(0);
            settings.put(setting.getSettingKey(), setting.getSettingValue());
            return null;
        }).when(config).updateSetting(any());
        when(store.transaction(any())).thenAnswer(call -> call.getArgument(0, Supplier.class).get());
        service = new EmailService(config, templates);
        ObjectProvider<MailQueue> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(queue);
        ReflectionTestUtils.setField(service, "encryptionSecret", "local-test-key-0123456789");
        ReflectionTestUtils.setField(service, "mailStore", store);
        ReflectionTestUtils.setField(service, "mailQueue", provider);
        controller = new EmailController(service);
        ReflectionTestUtils.setField(controller, "mailQueue", queue);
    }

    @Test
    void savesMaskedSettingsWithoutOverwritingExistingAuthorization() {
        var defaults = (Map<?, ?>) controller.config().getData();
        assertEquals(465, defaults.get("port"));
        assertEquals(false, defaults.get("configured"));
        assertThrows(BusinessException.class, () -> controller.saveConfig(Map.of("port", "65536")));
        assertThrows(BusinessException.class, () -> controller.saveConfig(Map.of("username", "invalid")));
        assertTrue(settings.isEmpty());
        var saved = (Map<?, ?>) controller.saveConfig(Map.of("username", " lab@example.org ", "password", "local-only")).getData();
        assertEquals(true, saved.get("passwordSet"));
        assertEquals(true, saved.get("configured"));
        assertFalse(saved.containsValue("local-only"));
        String original = settings.get("email_smtp_password");
        assertNotEquals("local-only", original);
        controller.saveConfig(Map.of("username", "lab@example.org", "password", saved.get("passwordMask").toString()));
        assertEquals(original, settings.get("email_smtp_password"));
        verify(queue, times(2)).kick();
        settings.put("email_smtp_port", "bad-data");
        assertEquals(465, service.getConfig().get("port"));
    }

    @Test
    void sendsUtf8HtmlUsingSavedConfigurationAndReportsFailures() throws Exception {
        var props = new Properties();
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        try (var senders = mockConstruction(JavaMailSenderImpl.class, (sender, context) -> {
            when(sender.getJavaMailProperties()).thenReturn(props);
            when(sender.createMimeMessage()).thenReturn(message);
            if (context.getCount() == 3) doThrow(new MessagingException("connection failed")).when(sender).testConnection();
            if (context.getCount() == 4) doThrow(new IllegalStateException("offline")).when(sender).send(message);
        })) {
            assertThrows(BusinessException.class, controller::testConfig);
            controller.saveConfig(Map.of("host", "mail.example.org", "port", "587", "username", "lab@example.org",
                    "fromName", "学习小组", "password", "local-only", "ssl", "false", "starttls", "true"));
            assertEquals(200, controller.testConfig().getCode());
            verify(senders.constructed().getFirst()).testConnection();
            service.deliver("test@example.org", "学习提醒", "<p>本周作业</p>");
            var transport = senders.constructed().get(1);
            verify(transport).setHost("mail.example.org");
            verify(transport).setPort(587);
            verify(transport).setPassword("local-only");
            verify(transport).send(message);
            assertEquals("true", props.get("mail.smtp.starttls.enable"));
            assertEquals("false", props.get("mail.smtp.ssl.enable"));
            message.saveChanges();
            assertEquals("学习提醒", message.getSubject());
            assertEquals("test@example.org", message.getAllRecipients()[0].toString());
            assertTrue(message.isMimeType("text/html"));
            assertEquals("<p>本周作业</p>", message.getContent());
            assertThrows(BusinessException.class, controller::testConfig);
            assertThrows(BusinessException.class, () -> service.deliver("test@example.org", "提醒", "消息"));
            settings.put("email_smtp_enabled", "false");
            assertFalse(service.sendingEnabled());
            assertThrows(BusinessException.class, () -> service.deliver("test@example.org", "提醒", "消息"));
            settings.put("email_smtp_password", "invalid");
            assertThrows(BusinessException.class, controller::testConfig);
            assertEquals(4, senders.constructed().size());
        }
    }

    @Test
    void restoresSoftDeletedTemplateAndChecksBindingsBeforeDeleting() {
        var dto = new EmailTemplateDTO();
        dto.setTemplateKey("welcome");
        dto.setTemplateName("入会");
        dto.setSubject("欢迎 {{ name }}");
        dto.setHtmlContent("<p>{{name}}</p>");
        dto.setEventKey("MEMBER_JOINED");
        var template = new EmailTemplate();
        template.setId(12L);
        template.setDeleted(1);
        when(templates.selectAnyByKey("welcome")).thenReturn(template);
        when(templates.selectById(12L)).thenReturn(template);
        when(templates.selectList(any())).thenReturn(List.of(template));
        assertEquals(200, controller.createTemplate(dto).getCode());
        verify(templates).restore(12L, "welcome", "入会", dto.getSubject(), dto.getHtmlContent(), "", true);
        assertThrows(BusinessException.class, () -> controller.createTemplate(dto));
        assertEquals(List.of(controller.template(12L).getData()), controller.templates().getData());
        var preview = (Map<?, ?>) controller.preview(12L, Map.of("name", "小林 & 小李")).getData();
        assertEquals("欢迎 小林 & 小李", preview.get("subject"));
        assertEquals("<p>小林 &amp; 小李</p>", preview.get("html"));
        dto.setTemplateName("欢迎入会");
        assertEquals(200, controller.updateTemplate(12L, dto).getCode());
        assertEquals("欢迎入会", template.getTemplateName());
        verify(queue).validateBoundTemplate(eq(12L), anyMap());
        verify(templates).updateById(template);
        var duplicate = new EmailTemplate();
        duplicate.setId(14L);
        when(templates.selectAnyByKey("welcome")).thenReturn(duplicate);
        assertThrows(BusinessException.class, () -> controller.updateTemplate(12L, dto));
        doThrow(new BusinessException("已绑定")).doNothing().when(store).requireUnbound(12L);
        assertThrows(BusinessException.class, () -> controller.deleteTemplate(12L));
        verify(templates, never()).deleteById(12L);
        controller.deleteTemplate(12L);
        verify(templates).deleteById(12L);
        assertThrows(BusinessException.class, () -> controller.template(404L));
        assertThrows(BusinessException.class, () -> controller.createTemplate(new EmailTemplateDTO()));
        dto.setHtmlContent("<script></script>");
        assertThrows(BusinessException.class, () -> controller.createTemplate(dto));
    }

    @Test
    void sendsRenderedTemplateThroughQueueAndAttributesOperatorActions() {
        var t = new EmailTemplate();
        t.setSubject("{{name}} 的进度");
        t.setHtmlContent("题单 {{task}}");
        when(templates.selectById(3L)).thenReturn(t);
        assertThrows(BusinessException.class, () -> controller.sendTest(Map.of("to", "invalid")));
        assertThrows(BusinessException.class, () -> controller.sendTest(Map.of("to", "test@example.org")));
        assertThrows(BusinessException.class, () -> controller.sendTest(Map.of("to", "test@example.org", "htmlContent", "正文")));
        assertEquals(400, assertThrows(BusinessException.class, () ->
                controller.sendTest(Map.of("to", "test@example.org", "templateId", "invalid"))).getCode());
        verifyNoInteractions(queue);
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(41L);
            controller.sendTest(Map.of("to", "test@example.org", "templateId", "3", "variables", Map.of("name", "小李", "task", "A&B")));
            verify(queue).enqueueTest("test@example.org", "小李 的进度", "题单 A&amp;B", 41L);
            controller.bind("MEMBER_JOINED", new EmailController.BindingRequest(3L, null));
            verify(queue).bind(MailHook.MEMBER_JOINED, 3L, Map.of(), 41L);
            controller.failedAction("retry", new EmailController.FailureAction(List.of("message-1")));
            verify(queue).failedAction(List.of("message-1"), "retry", 41L);
        }
        when(queue.bindings()).thenReturn(List.of(Map.of("templateId", 3L)));
        when(queue.status()).thenReturn(Map.of("pending", 8));
        when(queue.page("failed", 2, 10)).thenReturn(Map.of("total", 11));
        when(queue.failedDetail("message-1")).thenReturn(Map.of("status", "FAILED"));
        when(queue.history(9L, 1, 5)).thenReturn(Map.of("total", 2));
        assertEquals(List.of(Map.of("templateId", 3L)), controller.bindings().getData());
        assertTrue(((List<?>) controller.hooks().getData()).contains(MailHook.MEMBER_JOINED.definition()));
        assertEquals(Map.of("pending", 8), controller.status().getData());
        assertEquals(Map.of("total", 11), controller.delivery("failed", 2, 10).getData());
        assertEquals(Map.of("status", "FAILED"), controller.failed("message-1").getData());
        assertEquals(Map.of("total", 2), controller.history(9L, 1, 5).getData());
        controller.activate();
        verify(queue).kick();
    }
}
