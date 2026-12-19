package com.sap.jw.service;

import com.sap.common.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwGradeShareServiceTest {
    private static final JwGradeShareService.Owner A = new JwGradeShareService.Owner(1, "a");
    private static final JwGradeShareService.Owner B = new JwGradeShareService.Owner(1, "b");
    private static final JwGradeShareService.Owner OTHER = new JwGradeShareService.Owner(2, "a");

    private final AtomicLong now = new AtomicLong(Instant.parse("2026-12-18T10:05:00Z").toEpochMilli());
    private final JwGradeShareService shares = new JwGradeShareService(controlledClock());

    @AfterEach
    void close() {
        shares.close();
    }

    @Test
    void repeatedDownloadsAndLaterExportsKeepTheOriginalBytesAndDeadline() {
        long createdAt = now.get();
        byte[] original = {1, 2, 3};
        var link = create(A, original);
        var token = token(link);
        assertEquals(createdAt, link.createdAt());
        assertEquals(createdAt + 600_000, link.expiresAt());
        original[0] = 9;
        shares.download(token).orElseThrow().bytes()[1] = 9;

        now.addAndGet(300_000);
        create(A, new byte[] {4, 5, 6});
        assertArrayEquals(new byte[] {1, 2, 3}, shares.download(token).orElseThrow().bytes());
        assertEquals(link.expiresAt(), shares.info(token).orElseThrow().expiresAt());

        now.set(link.expiresAt() - 1);
        assertTrue(shares.download(token).isPresent());
        now.incrementAndGet();
        assertTrue(shares.info(token).isEmpty());
        assertTrue(shares.download(token).isEmpty());
        var restarted = new JwGradeShareService(controlledClock());
        try {
            assertTrue(restarted.download(token(create(A, new byte[] {7}))).isEmpty());
        } finally {
            restarted.close();
        }
    }

    @Test
    void concurrentUploadsCompeteForOneSlotAndOnlyOwnersCanReleaseIt() throws Exception {
        var first = create(A, new byte[] {1});
        create(A, new byte[] {2});
        var start = new CyclicBarrier(2);
        Callable<Integer> contender = () -> {
            start.await(5, TimeUnit.SECONDS);
            try {
                shares.create(A, "成绩-全部学期.pdf", "pdf", "全部学期", new byte[] {3});
                return 200;
            } catch (BusinessException error) {
                return error.getCode();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(contender);
            var two = pool.submit(contender);
            assertEquals(List.of(200, 409), List.of(one.get(6, TimeUnit.SECONDS), two.get(6, TimeUnit.SECONDS))
                    .stream().sorted().toList());
        }

        assertEquals(404, assertThrows(BusinessException.class, () -> shares.delete(B, first.id())).getCode());
        assertEquals(404, assertThrows(BusinessException.class, () -> shares.delete(OTHER, first.id())).getCode());
        assertArrayEquals(new byte[] {1}, shares.download(token(first)).orElseThrow().bytes());
        create(B, new byte[] {4});
        create(OTHER, new byte[] {5});
        assertEquals(409, assertThrows(BusinessException.class, () -> create(A, new byte[] {6})).getCode());

        shares.delete(A, first.id());
        assertTrue(shares.download(token(first)).isEmpty());
        create(A, new byte[] {7});
        now.addAndGet(600_000);
        create(A, new byte[] {8});
    }

    private Clock controlledClock() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenAnswer(ignored -> now.get());
        return clock;
    }

    private JwGradeShareService.Link create(JwGradeShareService.Owner owner, byte[] contents) {
        return shares.create(owner, "成绩-2026-1.md", "md", "2026-1", contents);
    }

    private String token(JwGradeShareService.Link link) {
        return link.path().substring(link.path().indexOf('#') + 1);
    }
}
