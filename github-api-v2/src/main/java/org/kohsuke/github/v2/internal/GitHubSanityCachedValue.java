package org.kohsuke.github.v2.internal;

import java.time.Instant;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * GitHubSanityCachedValue limits queries for a particular value to once per second.
 *
 * @param <T>
 *            the type of the value
 */
final class GitHubSanityCachedValue<T> {

    private long lastQueriedAtEpochSeconds = 0;
    private T lastResult = null;
    // Allow concurrent readers while a refresh is not needed.
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Lock readLock = lock.readLock();
    private final Lock writeLock = lock.writeLock();

    /**
     * Gets the value from the cache or calls the supplier if the cache is empty or out of date.
     *
     * @param query
     *            a supplier the returns an updated value. Only called if the cache is empty or out of date.
     * @return the value from the cache or the value returned from the supplier.
     */
    T get(Supplier<T> query) {
        readLock.lock();
        try {
            if (Instant.now().getEpochSecond() <= lastQueriedAtEpochSeconds) {
                return lastResult;
            }
        } finally {
            readLock.unlock();
        }
        writeLock.lock();
        try {
            if (Instant.now().getEpochSecond() > lastQueriedAtEpochSeconds) {
                lastResult = query.get();
                lastQueriedAtEpochSeconds = Instant.now().getEpochSecond();
            }
            return lastResult;
        } finally {
            writeLock.unlock();
        }
    }
}
