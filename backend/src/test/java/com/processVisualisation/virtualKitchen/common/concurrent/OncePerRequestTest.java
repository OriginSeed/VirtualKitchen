package com.processVisualisation.virtualKitchen.common.concurrent;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OncePerRequestTest {

    private Instant now = Instant.parse("2026-12-26T10:00:00Z");
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    @Test
    void aRepeatWhileTheFirstRuns_waitsForItsResult() throws Exception {
        OncePerRequest<Integer> requests = new OncePerRequest<>(Duration.ZERO);
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> requests.run("a", () -> {
            started.countDown();
            await(finish);
            return runs.incrementAndGet();
        }));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Integer> repeat = CompletableFuture.supplyAsync(() -> requests.run("a", runs::incrementAndGet));

        Thread.sleep(50);
        assertThat(repeat).isNotDone();
        finish.countDown();

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(repeat.get(5, TimeUnit.SECONDS)).isEqualTo(1);
    }

    @Test
    void aFinishedRequestIsRememberedForAWhile() {
        OncePerRequest<Integer> requests = new OncePerRequest<>(Duration.ofMinutes(10), clock);
        AtomicInteger runs = new AtomicInteger();

        requests.run("a", runs::incrementAndGet);
        now = now.plus(Duration.ofMinutes(9));
        assertThat(requests.run("a", runs::incrementAndGet)).isEqualTo(1);
        assertThat(requests.run("b", runs::incrementAndGet)).isEqualTo(2);
        now = now.plus(Duration.ofMinutes(2));
        assertThat(requests.run("a", runs::incrementAndGet)).isEqualTo(3);
    }

    @Test
    void aFailedRequestCanBeSentAgain() {
        OncePerRequest<Integer> requests = new OncePerRequest<>(Duration.ofMinutes(10), clock);

        assertThatThrownBy(() -> requests.run("a", () -> {
            throw new IllegalStateException("no");
        })).isInstanceOf(IllegalStateException.class).hasMessage("no");
        assertThat(requests.run("a", () -> 7)).isEqualTo(7);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
