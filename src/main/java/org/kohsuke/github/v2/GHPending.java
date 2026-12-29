package org.kohsuke.github.v2;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import javax.annotation.CheckForNull;

/**
 * Something that GitHub makes in the background, such as statistics, a report or a fork. The caller decides whether to
 * wait for it. Nothing happens on its own: a request goes out only when the caller calls {@link #poll()} or one of the
 * {@code await} methods, and none after the result is there.
 * <p>
 * To wait on another thread, use {@code CompletableFuture.supplyAsync(pending::await)}. Unlike the other objects of
 * this library, this one changes. Several threads can use it.
 *
 * @param <T>
 *            the type of the result
 */
public class GHPending<T> {

    /**
     * What GitHub said to one request.
     *
     * @param result
     *            the result, or null if GitHub is not ready
     * @param pause
     *            the time that GitHub wants to have before the next request
     */
    record Answer<T>(
        @CheckForNull T result,
        Duration pause) {
    }

    private static final GHPollStrategy DEFAULT_STRATEGY = GHPollStrategy.backoff(Duration.ofSeconds(1),
            Duration.ofSeconds(10));

    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(1);

    /**
     * Creates one that has its result, for tests.
     *
     * @param <T>
     *            the type of the result
     * @param result
     *            the result
     * @return the complete object, which sends no requests
     */
    public static <T> GHPending<T> completed(T result) {
        return new GHPending<>(new Answer<>(Objects.requireNonNull(result, "result"), Duration.ZERO), () -> {
            throw new IllegalStateException();
        });
    }

    /** Sends the first request at once. */
    static <T> GHPending<T> start(Supplier<Answer<T>> request) {
        return new GHPending<>(request.get(), request);
    }

    /** The {@link System#nanoTime()} before which GitHub does not want another request. */
    private long earliest;
    private final Supplier<Answer<T>> request;
    @CheckForNull
    private T result;

    GHPending(Answer<T> first, Supplier<Answer<T>> request) {
        this.request = request;
        accept(first);
    }

    /**
     * Waits for the result for up to a minute. Asks GitHub after one second, then after two, four and eight seconds,
     * and then every ten seconds, or less often if GitHub wants that.
     *
     * @return the result
     * @throws GHTimeoutException
     *             if GitHub is not ready after a minute
     */
    public T await() {
        return await(DEFAULT_TIMEOUT);
    }

    /**
     * Waits for the result. Asks GitHub as often as {@link #await()} does.
     *
     * @param timeout
     *            how long to wait at most
     * @return the result
     * @throws GHTimeoutException
     *             if GitHub is not ready after that time
     */
    public T await(Duration timeout) {
        return await(timeout, DEFAULT_STRATEGY);
    }

    /**
     * Waits for the result. If a request fails or someone interrupts the thread, this method throws a
     * {@link GHException}. You can call it again after that.
     *
     * @param timeout
     *            how long to wait at most
     * @param strategy
     *            how long to wait before each request
     * @return the result
     * @throws GHTimeoutException
     *             if GitHub is not ready after that time
     */
    public T await(Duration timeout, GHPollStrategy strategy) {
        long deadline = System.nanoTime() + timeout.toNanos();
        Optional<T> found = getResult();
        for (int attempt = 1; found.isEmpty(); attempt++) {
            long delay = Math.max(strategy.delayBefore(attempt).toNanos(), nanosUntilEarliest());
            long left = deadline - System.nanoTime();
            sleep(Math.min(delay, left));
            if (delay >= left) {
                throw new GHTimeoutException("GitHub was not ready after " + timeout);
            }
            found = poll();
        }
        return found.get();
    }

    /**
     * Gets the result if an earlier request found it. Sends no request.
     *
     * @return the result, or empty if GitHub was not ready
     */
    public synchronized Optional<T> getResult() {
        return Optional.ofNullable(result);
    }

    /**
     * Asks GitHub once and does not wait. Sends no request if the result is there.
     *
     * @return the result, or empty if GitHub is not ready
     */
    public synchronized Optional<T> poll() {
        if (result == null) {
            accept(request.get());
        }
        return getResult();
    }

    private void accept(Answer<T> answer) {
        result = answer.result();
        earliest = System.nanoTime() + answer.pause().toNanos();
    }

    private synchronized long nanosUntilEarliest() {
        return earliest - System.nanoTime();
    }

    private void sleep(long nanos) {
        try {
            Thread.sleep(Duration.ofNanos(Math.max(0, nanos)).toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GHException("Interrupted while waiting for GitHub", e);
        }
    }
}
