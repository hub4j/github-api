package org.kohsuke.github.v2;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import javax.annotation.CheckForNull;
import javax.annotation.CheckReturnValue;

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

    /** More than a century. The clock counts nanoseconds in a long, so a longer time could overflow. */
    static final Duration NO_LIMIT = Duration.ofNanos(Long.MAX_VALUE / 2);

    /** The shortest time between two requests, whatever the caller does. */
    private static final Duration SHORTEST_PAUSE = Duration.ofSeconds(1);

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
        Objects.requireNonNull(result, "result");
        return start(() -> new Answer<>(result, Duration.ZERO));
    }

    /** Finds the {@link System#nanoTime()} before which the library sends no other request. */
    private static long earliestAfter(Duration pause) {
        return System.nanoTime() + (pause.compareTo(SHORTEST_PAUSE) > 0 ? pause : SHORTEST_PAUSE).toNanos();
    }

    /** Sends the first request at once. */
    static <T> GHPending<T> start(Supplier<Answer<T>> request) {
        return new GHPending<>(request.get(), request);
    }

    private final Duration defaultTimeout;

    /** The {@link System#nanoTime()} before which the library sends no other request. */
    private long earliest;

    /** Lets one thread at a time send a request. It is not this object, which callers can lock too. */
    private final Object lock = new Object();
    private final Supplier<Answer<T>> request;
    /** Volatile, so that {@link #getResult()} does not wait for the request of another thread. */
    @CheckForNull
    private volatile T result;

    GHPending(Answer<T> first, Supplier<Answer<T>> request) {
        this(first, request, DEFAULT_TIMEOUT);
    }

    GHPending(Answer<T> first, Supplier<Answer<T>> request, Duration defaultTimeout) {
        this.defaultTimeout = defaultTimeout;
        this.request = request;
        this.result = first.result();
        this.earliest = earliestAfter(first.pause());
    }

    /**
     * Waits for the result for up to a minute. Asks GitHub after one second, then after two, four and eight seconds,
     * and then every ten seconds, or less often if GitHub wants that.
     * <p>
     * For {@linkplain GHNotifications#poll notifications}, this has no time limit, because nobody knows when the next
     * one comes. It ends when there is one, when a request fails, or when someone interrupts the thread.
     *
     * @return the result
     * @throws GHTimeoutException
     *             if GitHub is not ready after a minute
     */
    public T await() {
        return await(defaultTimeout);
    }

    /**
     * Waits for the result. Asks GitHub as often as {@link #await()} does, and once more when the time is over, unless
     * that is too early: see {@link #poll()}.
     *
     * @param timeout
     *            how long to wait at most, without the time that the requests take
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
     * <p>
     * When the time is over, this method asks GitHub once more, unless that is too early: see {@link #poll()}.
     *
     * @param timeout
     *            how long to wait at most, without the time that the requests take
     * @param strategy
     *            how long to wait before each request. The library waits at least a second.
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
            found = poll(); // also at the end of the time, which can be sooner than the strategy wants
            if (found.isEmpty() && delay >= left) {
                throw new GHTimeoutException("GitHub was not ready after " + timeout);
            }
        }
        return found.get();
    }

    /**
     * Gets the result if an earlier request found it. Sends no request.
     *
     * @return the result, or empty if GitHub was not ready
     */
    @CheckReturnValue
    public Optional<T> getResult() {
        return Optional.ofNullable(result);
    }

    /**
     * Asks GitHub once and does not wait. Sends no request if the result is there, or if the last request was less than
     * a second ago. If GitHub asked for a longer pause, that counts.
     *
     * @return the result, or empty if it is not there or if it is too early to ask
     */
    public Optional<T> poll() {
        synchronized (lock) {
            if (result == null && earliest - System.nanoTime() <= 0) {
                earliest = earliestAfter(SHORTEST_PAUSE); // also if the request fails
                Answer<T> answer = request.get();
                result = answer.result();
                earliest = earliestAfter(answer.pause());
            }
            return Optional.ofNullable(result);
        }
    }

    private long nanosUntilEarliest() {
        synchronized (lock) {
            return earliest - System.nanoTime();
        }
    }

    private void sleep(long nanos) {
        try {
            // rounds up, because a request that is too early does not go out
            Thread.sleep(Duration.ofNanos(Math.max(0, nanos)).plusNanos(999_999).toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GHException("Interrupted while waiting for GitHub", e);
        }
    }

    /** How long {@link #await()} waits. */
    final Duration defaultTimeout() {
        return defaultTimeout;
    }
}
