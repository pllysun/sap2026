package com.sap.jw.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.sap.common.BusinessException;
import com.sap.jw.client.*;
import com.sap.jw.dto.*;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.service.*;
import com.sap.jw.vo.*;
import com.sap.service.AppAccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwControllerWorkflowTest {
    @Mock JwCredentialService credentials;
    @Mock JwSessionManager sessions;
    @Mock JwQualitySessionManager quality;
    @Mock JwScheduleService schedules;
    @Mock JwGradeRefreshService grades;
    @Mock JwExamService exams;
    @Mock JwEvaluationService evaluations;
    @Mock JwAuthClient client;
    @Mock AppAccessService access;
    @Spy PendingLoginManager pending = new PendingLoginManager();
    @InjectMocks JwController controller;

    private MockedStatic<StpUtil> member() {
        var current = mockStatic(StpUtil.class);
        current.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
        return current;
    }

    private static JwBindDTO request(String account) {
        var dto = new JwBindDTO();
        dto.setAccount(account);
        dto.setPassword("fixture");
        return dto;
    }

    @Test void accountListStatusRemarkAndRemovalStayConsistent() {
        try (var current = member()) {
            assertEquals(Map.of("needCaptcha", false), controller.bind(request("demo")).getData());
            verify(credentials).save(7L, "demo", "fixture");
            var c = new JwCredential();
            c.setJwAccount("demo");
            c.setRemark("本校");
            when(credentials.listByUser(7L)).thenReturn(List.of(c));
            when(credentials.defaultAccount(7L)).thenReturn("demo");
            assertEquals(Map.of("bound",true,"count",1,"account","demo"), controller.status().getData());
            var account = (Map<?,?>) ((List<?>) controller.accounts().getData()).getFirst();
            assertEquals("本校", account.get("remark"));
            assertEquals("demo", account.get("account"));
            assertEquals(java.util.Set.of("remark","lastSyncAt","account"), account.keySet());
            var edit = new JwRemarkDTO();
            edit.setAccount("demo");
            edit.setRemark("新名称");
            controller.updateAccountRemark(edit);
            verify(credentials).updateRemark(7L, "demo", "新名称");
            controller.unbind("demo");
            verify(credentials).unbind(7L, "demo");
            verify(sessions).invalidate(7L, "demo");
            verify(quality, times(2)).invalidate(7L, "demo");
        }
    }

    @Test void resolvesDefaultAndTrimsExplicitAccountForEachDataSource() {
        try (var current = member()) {
            assertThrows(BusinessException.class, () -> controller.grades(null));
            when(credentials.defaultAccount(7L)).thenReturn("first");
            var schedule = new ScheduleVO();
            schedule.getTerms().add(new TermVO());
            when(schedules.getSchedule(7L, "first", null)).thenReturn(schedule);
            when(schedules.getSchedule(7L, "second", "spring")).thenReturn(schedule);
            assertSame(schedule.getTerms(), controller.terms(" ").getData());
            assertSame(schedule, controller.schedule(" second ", "spring").getData());
            when(grades.refresh(7L, "second")).thenReturn(
                    new JwGradeRefreshService.Refresh(List.of(), Instant.EPOCH));
            controller.grades("second ");
            controller.exams(null, "fall");
            controller.evalList(null, "spring");
            controller.evalForm("second", 10L, 15L);
            var answer = new EvalSubmitDTO();
            answer.setAccount("second");
            controller.evalSubmit(answer);
            controller.evalAuto(null);
            verify(grades).refresh(7L, "second");
            verify(exams).getExams(7L, "first", "fall");
            verify(evaluations).getOverview(7L,"first","spring");
            verify(evaluations).getForm(7L,"second",10L,15L);
            verify(evaluations).submit(7L,"second",answer);
            verify(evaluations).autoEvaluate(7L,"first",null,null,null);
            verify(access, times(10)).requireFullAccess(7L);
        }
    }

    @Test void manualImageRetryKeepsPendingBindingUntilSuccess() {
        try (var current = member()) {
            var context = mock(PendingCas.class);
            var result = mock(JwHttpSession.class);
            when(sessions.loginAndCache(7L,"demo","fixture"))
                    .thenThrow(new CaptchaRequiredException(context, new byte[]{1}));
            when(client.continueWithCaptcha(context, "input"))
                    .thenThrow(new CaptchaRequiredException(context, new byte[]{2})).thenReturn(result);
            var initial = (Map<?,?>) controller.bind(request("demo")).getData();
            assertEquals("AQ==", initial.get("captchaImage"));
            var reply = new JwCaptchaDTO();
            reply.setChallengeId((String) initial.get("challengeId"));
            reply.setCode("input");
            var retry = (Map<?,?>) controller.bindCaptcha(reply).getData();
            assertEquals(reply.getChallengeId(), retry.get("challengeId"));
            assertEquals("Ag==", retry.get("captchaImage"));
            verify(credentials, never()).save(anyLong(),anyString(),anyString());
            assertEquals(Map.of("needCaptcha",false), controller.bindCaptcha(reply).getData());
            verify(credentials).save(7L,"demo","fixture");
            verify(sessions).cache(7L,"demo",result);
            assertNull(pending.get(reply.getChallengeId()));
            assertThrows(BusinessException.class, () -> controller.bindCaptcha(reply));
        }
    }

    @Test void manualConfirmationMayBeResentBeforeSaving() {
        try (var current = member()) {
            var context = mock(PendingCas.class);
            var result = mock(JwHttpSession.class);
            when(sessions.loginAndCache(7L,"demo","fixture"))
                    .thenThrow(new MfaRequiredException(context, "***01"));
            when(client.continueWithMfa(context, "input")).thenReturn(result);
            var initial = (Map<?,?>) controller.bind(request("demo")).getData();
            assertEquals("***01", initial.get("phone"));
            var reply = new JwCaptchaDTO();
            reply.setChallengeId((String) initial.get("challengeId"));
            reply.setCode("input");
            assertEquals(Map.of("needMfa",true), controller.bindMfaResend(reply).getData());
            verify(client).sendSms(context);
            verify(credentials, never()).save(anyLong(),anyString(),anyString());
            assertEquals(Map.of("needMfa",false), controller.bindMfa(reply).getData());
            verify(sessions).cache(7L,"demo",result);
            verify(credentials).save(7L,"demo","fixture");
            assertThrows(BusinessException.class, () -> controller.bindMfa(reply));
            assertThrows(BusinessException.class, () -> controller.bindMfaResend(reply));
        }
    }

    @Test void twoSimultaneousGuestBindingsCanOnlyPersistOneAccount() throws Exception {
        var ready = new CyclicBarrier(2);
        var stored = new AtomicReference<JwCredential>();
        when(credentials.listByUser(7L)).thenAnswer(i -> {
            var value = stored.get();
            return value == null ? List.of() : List.of(value);
        });
        doAnswer(i -> {
            var value = new JwCredential();
            value.setJwAccount(i.getArgument(1));
            stored.set(value);
            return null;
        }).when(credentials).save(eq(7L),anyString(),anyString());
        when(sessions.loginAndCache(eq(7L),anyString(),anyString())).thenAnswer(i -> {
            ready.await(10, TimeUnit.SECONDS);
            return mock(JwHttpSession.class);
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = List.of("first", "second").stream()
                    .map(account -> executor.submit(() -> {
                        try (var current = member()) {
                            return controller.bind(request(account)).getCode();
                        } catch (BusinessException ex) {
                            return ex.getCode();
                        }
                    })).toList();
            int a = results.get(0).get(15, TimeUnit.SECONDS);
            int b = results.get(1).get(15, TimeUnit.SECONDS);
            assertEquals(List.of(200,409), java.util.stream.Stream.of(a,b).sorted().toList());
            assertEquals(a == 200 ? "first" : "second", stored.get().getJwAccount());
            verify(credentials).save(eq(7L),anyString(),anyString());
        }
    }
}
