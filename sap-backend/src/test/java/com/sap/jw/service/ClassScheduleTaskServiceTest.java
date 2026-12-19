package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwAuthClient;
import com.sap.jw.client.JwHttpSession;
import com.sap.jw.client.MfaRequiredException;
import com.sap.jw.client.PendingCas;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassScheduleTaskServiceTest {
    final ClassScheduleService schedules = mock(ClassScheduleService.class);
    final PendingClassScheduleManager pending = new PendingClassScheduleManager();
    final JwAuthClient auth = mock(JwAuthClient.class);
    final JwSessionManager sessions = mock(JwSessionManager.class);
    final ArrayDeque<Runnable> work = new ArrayDeque<>();
    final ClassScheduleTaskService tasks = new ClassScheduleTaskService(schedules, pending, auth, sessions, work::add);
    final String batch = UUID.randomUUID().toString();

    @Test void startReturnsBatchBeforeNetworkAndRejectsConcurrentCollection() {
        var accepted = tasks.start(10L, 10L, "test", "password", "term", batch);
        assertEquals(batch, accepted.get("batchId"));
        verify(schedules, never()).pullWithCredentials(any(), any(), any(), any(), any(), any(), any());
        assertThrows(BusinessException.class, () -> tasks.start(10L, 10L, "test", "password", "term", null));
        tasks.start(10L, 10L, "test", "password", "term", batch);
        assertEquals(1, work.size(), "同批次重试不应重复采集");
        work.remove().run();
        verify(schedules).pullWithCredentials(10L, "test", "password", "term", "MANUAL", null, batch);
        assertNull(tasks.activeBatchId());
    }

    @Test void smsWaitCanResumeSameBatchAndChallengeIsOnlyVisibleToInitiator() {
        var cas = mock(PendingCas.class);
        when(schedules.pullWithCredentials(any(), any(), any(), any(), any(), any(), any())).thenThrow(new MfaRequiredException(cas, "138****0000"));
        when(schedules.progress(batch)).thenAnswer(call -> new HashMap<>(Map.of("status", "PENDING")));
        tasks.start(10L, 10L, "test", "password", "term", batch);
        work.remove().run();
        assertEquals(batch, tasks.activeBatchId());
        assertFalse(tasks.progress(batch, 20L).containsKey("challengeId"));
        String challenge = (String) tasks.progress(batch, 10L).get("challengeId");
        assertNotNull(challenge);
        assertThrows(BusinessException.class, () -> tasks.resume(20L, challenge, "123456"));
        var session = mock(JwHttpSession.class);
        when(auth.continueWithMfa(cas, "123456")).thenReturn(session);
        tasks.resume(10L, challenge, "123456");
        verifyNoInteractions(sessions);
        work.remove().run();
        verifyNoInteractions(sessions);
        verify(schedules).pullWithSession(10L, "test", "term", "MANUAL", null, batch, session);
        assertNull(tasks.activeBatchId());
    }

    @Test void expiredSmsSessionReleasesTaskAndRecordsTerminalFailure() {
        when(schedules.pullWithCredentials(any(), any(), any(), any(), any(), any(), any())).thenThrow(new MfaRequiredException(mock(PendingCas.class), "phone"));
        when(schedules.progress(batch)).thenAnswer(call -> new HashMap<>());
        tasks.start(10L, 10L, "test", "password", null, batch); work.remove().run();
        String challenge = (String) tasks.progress(batch, 10L).get("challengeId");
        pending.remove(challenge);
        tasks.expirePending();
        assertNull(tasks.activeBatchId());
        verify(schedules).recordTaskState(eq(batch), eq("FAILED"), contains("超时"));
    }

    @Test void workerRecoveryAndOwnerSelection() throws Exception {
        var finished = new java.util.concurrent.CountDownLatch(1);
        when(schedules.pullAs(20L, null, "T", "MANUAL", 10L, null, batch)).thenAnswer(call -> {
            assertEquals("class-schedule-collector", Thread.currentThread().getName());
            assertTrue(Thread.currentThread().isDaemon());
            finished.countDown();
            return Map.of();
        });
        var actual = new ClassScheduleTaskService(schedules, pending, auth, sessions);
        try {
            actual.recover();
            verify(schedules).recoverInterruptedPulls();
            assertEquals(batch, actual.start(20L, 10L, null, null, "T", batch).get("batchId"));
            assertTrue(finished.await(5, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            actual.close();
        }
    }

    @Test void collectionRejectionAndLogFailureBothReleaseActiveSlot() {
        var rejected = new ClassScheduleTaskService(schedules, pending, auth, sessions,
                action -> { throw new java.util.concurrent.RejectedExecutionException(); });
        assertThrows(BusinessException.class, () -> rejected.start(10L, 10L, null, null, "T", batch));
        verify(schedules).recordTaskState(eq(batch), eq("FAILED"), contains("未能启动"));
        assertNull(rejected.activeBatchId());

        when(schedules.pullAs(any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException());
        doThrow(new IllegalStateException("log unavailable")).when(schedules)
                .recordTaskState(anyString(), eq("FAILED"), contains("采集任务异常"));
        String generated = (String) tasks.start(10L, 10L, null, null, "T", null).get("batchId");
        assertDoesNotThrow(() -> UUID.fromString(generated));
        assertThrows(IllegalStateException.class, () -> work.remove().run());
        assertNull(tasks.activeBatchId());
    }

    @Test void pendingTaskHandlesRetryAndTerminalCollectionFailure() {
        var cas = mock(PendingCas.class);
        when(schedules.pullWithCredentials(any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new MfaRequiredException(cas, null));
        when(schedules.progress(batch)).thenAnswer(call -> new HashMap<>());
        tasks.start(10L, 10L, "demo", "fixture", "T", batch);
        work.remove().run();
        String id = (String) tasks.progress(batch, 10L).get("challengeId");
        assertThrows(BusinessException.class, () -> tasks.resend(20L, id));
        assertEquals(Map.of("challengeId", id, "phone", ""), tasks.resend(10L, id));
        verify(auth).sendSms(cas);
        assertThrows(BusinessException.class, () -> tasks.resume(10L, id, " "));
        var session = mock(JwHttpSession.class);
        when(auth.continueWithMfa(cas, "fixture")).thenThrow(new IllegalArgumentException("retry")).thenReturn(session);
        tasks.resume(10L, id, "fixture");
        assertEquals(409, assertThrows(BusinessException.class, () -> tasks.resume(10L, id, "fixture")).getCode());
        work.remove().run();
        verify(schedules).recordTaskState(batch, "PENDING", "retry");
        assertEquals(id, tasks.progress(batch, 10L).get("challengeId"));
        when(schedules.pullWithSession(any(), any(), any(), any(), any(), any(), eq(session)))
                .thenThrow(new IllegalStateException("collection failed"));
        tasks.resume(10L, id, "fixture");
        work.remove().run();
        verify(schedules).recordTaskState(batch, "FAILED", "collection failed");
        assertNull(tasks.activeBatchId());
    }

    @Test void rejectedContinuationRestoresPendingState() {
        var first = new java.util.concurrent.atomic.AtomicBoolean(true);
        var partial = new ClassScheduleTaskService(schedules, pending, auth, sessions, job -> {
            if (first.getAndSet(false)) work.add(job);
            else throw new java.util.concurrent.RejectedExecutionException();
        });
        when(schedules.pullWithCredentials(any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new MfaRequiredException(mock(PendingCas.class), "masked"));
        when(schedules.progress(batch)).thenAnswer(call -> new HashMap<>());
        partial.start(10L, 10L, "demo", "fixture", "T", batch);
        work.remove().run();
        String id = (String) partial.progress(batch, 10L).get("challengeId");
        assertThrows(BusinessException.class, () -> partial.resume(10L, id, "fixture"));
        verify(schedules).recordTaskState(eq(batch), eq("PENDING"), contains("无法启动"));
        assertEquals(id, partial.progress(batch, 10L).get("challengeId"));
    }
}
