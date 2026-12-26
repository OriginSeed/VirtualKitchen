package com.processVisualisation.virtualKitchen.common.concurrent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Does the work of a request once, however often it is sent. A client that never got the answer sends the same request
 * id again: while the first one still runs, the repeat waits for its result; for {@code remember} after it finished,
 * the repeat gets that result. A failed request is forgotten, so sending it again tries again. Holds within this server.
 */
public final class OncePerRequest<T> {

    private static final class Run<T> {
        private final CompletableFuture<T> result = new CompletableFuture<>();
        private volatile Instant doneAt;
    }

    private final ConcurrentHashMap<String, Run<T>> runs = new ConcurrentHashMap<>();
    private final Duration remember;
    private final Clock clock;

    public OncePerRequest(Duration remember) {
        this(remember, Clock.systemUTC());
    }

    OncePerRequest(Duration remember, Clock clock) {
        this.remember = remember;
        this.clock = clock;
    }

    public T run(String requestKey, Supplier<T> work) {
        forgetOld();
        Run<T> mine = new Run<>();
        Run<T> earlier = runs.putIfAbsent(requestKey, mine);
        if (earlier != null) {
            return resultOf(earlier);
        }
        try {
            T result = work.get();
            mine.doneAt = clock.instant();
            mine.result.complete(result);
            if (remember.isZero()) {
                runs.remove(requestKey, mine);
            }
            return result;
        } catch (RuntimeException | Error e) {
            runs.remove(requestKey, mine);
            mine.result.completeExceptionally(e);
            throw e;
        }
    }

    private void forgetOld() {
        Instant oldest = clock.instant().minus(remember);
        runs.values().removeIf(run -> run.doneAt != null && run.doneAt.isBefore(oldest));
    }

    private static <T> T resultOf(Run<T> run) {
        try {
            return run.result.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw e;
        }
    }
}
