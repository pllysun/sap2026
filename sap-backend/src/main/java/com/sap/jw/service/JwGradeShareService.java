package com.sap.jw.service;

import com.sap.common.BusinessException;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class JwGradeShareService {
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;
    private static final int MAX_TOTAL_LINKS = 1024;
    private static final int MAX_LINKS_PER_ACCOUNT = 3;
    private static final Duration TTL = Duration.ofMinutes(10);

    public record Owner(long userId, String account) {}
    public record Link(String id, String path, long createdAt, long expiresAt) {}
    public record ManagedLink(String id, String path, String scope, String format, long createdAt, long expiresAt) {}
    public record FileInfo(String filename, String format, String scope, int size, long expiresAt) {}
    public record Download(FileInfo info, byte[] bytes) {}

    private record Entry(Owner owner, String token, Link link, FileInfo info, byte[] bytes,
                         ScheduledFuture<?> expiration) {}

    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> byId = new HashMap<>();
    private final Map<String, Entry> byToken = new HashMap<>();
    private final ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("grade-share-expiration").factory());
    private long totalBytes;

    public JwGradeShareService() {
        this(Clock.systemUTC());
    }

    JwGradeShareService(Clock clock) {
        this.clock = clock;
        scheduler.setRemoveOnCancelPolicy(true);
    }

    public synchronized Link create(Owner owner, String filename, String format, String scope, byte[] bytes) {
        long now = clock.millis();
        removeExpired(now);
        long count = byId.values().stream().filter(entry -> entry.owner().equals(owner)).count();
        if (count >= MAX_LINKS_PER_ACCOUNT) {
            throw new BusinessException(409, "有效链接已达 3 条，删除一条后可继续生成");
        }
        if (byId.size() >= MAX_TOTAL_LINKS || totalBytes + bytes.length > MAX_TOTAL_BYTES) {
            throw new BusinessException(503, "分享服务繁忙，请稍后再试");
        }

        String id = UUID.randomUUID().toString();
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        long expiresAt = now + TTL.toMillis();
        Link link = new Link(id, "api/jw/grade-share/receive#" + token, now, expiresAt);
        FileInfo info = new FileInfo(filename, format, scope, bytes.length, expiresAt);
        ScheduledFuture<?> expiration = scheduler.schedule(() -> expire(id), TTL.toMillis(), TimeUnit.MILLISECONDS);
        Entry entry = new Entry(owner, token, link, info, bytes.clone(), expiration);
        byId.put(id, entry);
        byToken.put(token, entry);
        totalBytes += bytes.length;
        return link;
    }

    public synchronized List<ManagedLink> list(Owner owner) {
        removeExpired(clock.millis());
        return byId.values().stream()
                .filter(entry -> entry.owner().equals(owner))
                .map(entry -> {
                    Link link = entry.link();
                    FileInfo info = entry.info();
                    return new ManagedLink(link.id(), link.path(), info.scope(), info.format(),
                            link.createdAt(), link.expiresAt());
                })
                .sorted(Comparator.comparingLong(ManagedLink::createdAt).reversed().thenComparing(ManagedLink::id))
                .toList();
    }

    public synchronized void delete(Owner owner, String id) {
        removeExpired(clock.millis());
        Entry entry = byId.get(id);
        if (entry == null || !entry.owner().equals(owner)) {
            throw new BusinessException(404, "链接不存在或已失效");
        }
        remove(entry);
    }

    public synchronized Optional<FileInfo> info(String token) {
        return active(token).map(Entry::info);
    }

    public synchronized Optional<Download> download(String token) {
        return active(token).map(entry -> new Download(entry.info(), entry.bytes().clone()));
    }

    private Optional<Entry> active(String token) {
        removeExpired(clock.millis());
        return Optional.ofNullable(byToken.get(token));
    }

    private synchronized void expire(String id) {
        Entry entry = byId.get(id);
        if (entry != null) remove(entry);
    }

    private void removeExpired(long now) {
        for (Entry entry : byId.values().stream().filter(value -> value.link().expiresAt() <= now).toList()) {
            remove(entry);
        }
    }

    private void remove(Entry entry) {
        byId.remove(entry.link().id());
        byToken.remove(entry.token());
        totalBytes -= entry.bytes().length;
        entry.expiration().cancel(false);
    }

    @PreDestroy
    public synchronized void close() {
        scheduler.shutdownNow();
        byId.clear();
        byToken.clear();
        totalBytes = 0;
    }
}
