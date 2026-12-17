package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.*;
import com.sap.jw.config.JwProperties;
import com.sap.jw.entity.JwCredential;
import org.junit.jupiter.api.Test;

import java.util.concurrent.*;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwSessionLifecycleTest {
    private final JwAuthClient client = mock(JwAuthClient.class);
    private final JwCredentialService bindings = mock(JwCredentialService.class);
    private final PendingLoginManager pending = new PendingLoginManager();
    private final JwProperties config = new JwProperties();
    private final JwSessionManager service = new JwSessionManager(client,bindings,config,pending);

    @Test void simultaneousCourseExamAndGradeRequestsShareOneRefresh() throws Exception {
        var old = mock(JwHttpSession.class);
        when(old.isExpired(anyInt())).thenReturn(true);
        service.cache(1L,"demo",old);
        var current = mock(JwHttpSession.class);
        var start = new CyclicBarrier(4);
        var binding = binding(21L);
        when(bindings.get(1L,"demo")).thenAnswer(invocation -> {
            start.await(8, TimeUnit.SECONDS);
            return binding;
        });
        when(bindings.getDecryptedPassword(binding)).thenReturn("fixture");
        when(client.login("demo","fixture")).thenReturn(current);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = IntStream.range(0,4)
                    .mapToObj(i -> pool.submit(() -> service.getSession(1L,"demo"))).toList();
            for (var task : tasks) assertSame(current, task.get(12,TimeUnit.SECONDS));
        }
        verify(client).login("demo","fixture");
        verify(bindings,times(4)).get(1L,"demo");
    }

    @Test void collectionIsEphemeralAndPeriodicCleanupRetainsFreshData() {
        var bound = mock(JwHttpSession.class);
        var collection = mock(JwHttpSession.class);
        var replacement = mock(JwHttpSession.class);
        var binding = binding(21L);
        when(bindings.get(1L,"demo")).thenReturn(binding);
        when(bindings.getDecryptedPassword(binding)).thenReturn("fixture");
        when(client.login("demo","fixture")).thenReturn(bound,collection,replacement);
        assertSame(bound,service.loginAndCache(1L,"demo","fixture"));
        assertSame(collection,service.loginEphemeral("demo","fixture"));
        service.purgeExpiredSessions();
        assertSame(bound,service.getSession(1L,"demo"));
        when(bound.isExpired(anyInt())).thenReturn(true);
        service.purgeExpiredSessions();
        assertSame(replacement,service.getSession(1L,"demo"));
        service.invalidate(1L,"demo");
        verify(client,times(3)).login("demo","fixture");
    }

    @Test void backgroundSyncReportsRequiredHumanInteractionWithoutRecordingSuccess() {
        var binding = binding(21L);
        when(bindings.get(1L, "demo")).thenReturn(binding);
        when(bindings.getDecryptedPassword(binding)).thenReturn("fixture");
        var context = mock(PendingCas.class);
        when(client.login("demo","fixture"))
                .thenThrow(new CaptchaRequiredException(context, new byte[]{1}))
                .thenThrow(new MfaRequiredException(context, "***01"));
        assertTrue(assertThrows(BusinessException.class,
                () -> service.getSession(1L,"demo")).getMessage().contains("重新绑定"));
        var prompt = assertThrows(JwMfaPendingException.class, () -> service.getSession(1L,"demo"));
        assertEquals("***01", prompt.getPhone());
        assertEquals(1L, pending.get(prompt.getChallengeId()).userId);
        assertEquals(21L, pending.get(prompt.getChallengeId()).reauthenticationBindingId);
        verify(bindings,never()).markSynced(anyLong(),anyString());
    }

    @Test void staleSchoolLoginCannotAssignAChallengeToAReplacementBinding() {
        var original = binding(21L);
        when(bindings.get(1L, "demo")).thenReturn(original, binding(22L));
        when(bindings.getDecryptedPassword(original)).thenReturn("fixture");
        when(client.login("demo", "fixture"))
                .thenThrow(new MfaRequiredException(mock(PendingCas.class), "***01"));
        assertThrows(BusinessException.class, () -> service.getSession(1L, "demo"));
    }

    private static JwCredential binding(long id) {
        var binding = new JwCredential();
        binding.setJwAccount("demo");
        binding.setId(id);
        binding.setStatus(1);
        return binding;
    }

    @Test void evaluationCacheIsPerMemberAndInvalidationOnlyAffectsThatMember() {
        var gateway = mock(JwSessionManager.class);
        var qualityClient = mock(JwQualityAuthClient.class);
        var manager = new JwQualitySessionManager(gateway,qualityClient,config);
        var first = mock(JwHttpSession.class);
        var second = mock(JwHttpSession.class);
        var initial = mock(JwQualitySession.class);
        var other = mock(JwQualitySession.class);
        var renewed = mock(JwQualitySession.class);
        when(gateway.getSession(1L,"demo")).thenReturn(first);
        when(gateway.getSession(2L,"demo")).thenReturn(second);
        when(qualityClient.login(first)).thenReturn(initial, renewed);
        when(qualityClient.login(second)).thenReturn(other);
        assertSame(initial,manager.getSession(1L,"demo"));
        assertSame(other,manager.getSession(2L,"demo"));
        manager.invalidate(1L,"demo");
        assertSame(renewed,manager.getSession(1L,"demo"));
        assertSame(other,manager.getSession(2L,"demo"));
        verify(qualityClient).login(second);
    }
}
