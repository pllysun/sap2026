package com.sap.jw.service;

import com.sap.common.BusinessException;
import com.sap.jw.client.JwMfaPendingException;
import com.sap.jw.entity.JwCredential;
import com.sap.jw.vo.GradeVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/** 对同一 SAP 用户和教务绑定合并主动查询，按原完成时间复用查询结果。 */
@Service
public class JwGradeRefreshService {
    private static final Duration SUCCESS_TTL = Duration.ofMinutes(10);
    private static final Duration FAILURE_TTL = Duration.ofMinutes(1);

    private final JwGradeService grades;
    private final JwCredentialService credentials;
    private final Clock clock;
    private final ConcurrentHashMap<Binding, Attempt> attempts = new ConcurrentHashMap<>();

    @Autowired
    public JwGradeRefreshService(JwGradeService grades, JwCredentialService credentials) {
        this(grades, credentials, Clock.systemUTC());
    }

    public JwGradeRefreshService(JwGradeService grades, JwCredentialService credentials, Clock clock) {
        this.grades = grades;
        this.credentials = credentials;
        this.clock = clock;
    }

    public Refresh refresh(long userId, String account) {
        Binding binding = requireBinding(userId, account);
        Attempt candidate = new Attempt();
        Attempt selected = attempts.compute(binding, (ignored, current) ->
                current == null || current.expiredAt(clock.instant()) ? candidate : current);
        if (selected == candidate) runQuery(binding, selected);

        try {
            return selected.result();
        } finally {
            if (!binding.equals(requireBinding(userId, account))) throw bindingUnavailable();
        }
    }

    private void runQuery(Binding binding, Attempt attempt) {
        try {
            List<GradeVO> result = List.copyOf(grades.getGrades(binding.userId(), binding.account()));
            Instant completedAt = clock.instant();
            attempt.expiresAt = completedAt.plus(SUCCESS_TTL);
            attempt.future.complete(new Refresh(result, completedAt));
        } catch (JwMfaPendingException challenge) {
            // 同一轮并发请求共享挑战。短信续登后重新查询，无需等待失败冷却。
            attempt.future.completeExceptionally(challenge);
            attempts.remove(binding, attempt);
        } catch (RuntimeException | Error failure) {
            attempt.expiresAt = clock.instant().plus(FAILURE_TTL);
            attempt.future.completeExceptionally(failure);
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void purgeExpiredAttempts() {
        Instant now = clock.instant();
        attempts.values().removeIf(attempt -> attempt.expiredAt(now));
    }

    private Binding requireBinding(long userId, String account) {
        JwCredential credential = credentials.get(userId, account);
        if (credential == null || !Objects.equals(credential.getStatus(), 1)) throw bindingUnavailable();
        return new Binding(userId, credential.getJwAccount(), credential.getId());
    }

    private static BusinessException bindingUnavailable() {
        return new BusinessException(403, "尚未绑定该教务账号或绑定已失效");
    }

    public record Refresh(List<GradeVO> grades, Instant refreshedAt) {}

    // 解绑后重新绑定会产生新的主键，旧查询不能跨绑定复用。
    private record Binding(long userId, String account, Long credentialId) {}

    private static final class Attempt {
        private final CompletableFuture<Refresh> future = new CompletableFuture<>();
        private volatile Instant expiresAt;

        boolean expiredAt(Instant now) {
            Instant expires = expiresAt;
            return future.isDone() && expires != null && !now.isBefore(expires);
        }

        Refresh result() {
            try {
                return future.join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException failure) throw failure;
                if (e.getCause() instanceof Error failure) throw failure;
                throw e;
            }
        }
    }
}
