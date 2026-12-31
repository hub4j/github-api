package org.kohsuke.github.v2;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import javax.annotation.Nonnull;

/**
 * Items that load one page at a time, as the caller reaches them.
 * <p>
 * Every loop, {@link #stream()} and {@link #toList()} sends its requests again. Keep the list if you need it twice.
 *
 * @param <T>
 *            the type of the items
 */
public class PagedIterable<T> implements Iterable<T> {

    /**
     * Wraps items that are already there, for tests.
     *
     * @param <T>
     *            the type of the items
     * @param items
     *            the items
     * @return an iterable that sends no requests
     */
    @Nonnull
    public static <T> PagedIterable<T> of(@Nonnull Collection<? extends T> items) {
        List<T> copy = List.copyOf(items);
        return new PagedIterable<>(copy::iterator);
    }

    private final Supplier<Iterator<T>> source;

    /** Whether GitHub has so many items that {@link #toList()} refuses to load them. */
    final boolean tooLong;

    /**
     * @param source
     *            prepares the requests for one loop, without sending any
     */
    PagedIterable(Supplier<Iterator<T>> source) {
        this(source, false);
    }

    PagedIterable(Supplier<Iterator<T>> source, boolean tooLong) {
        this.source = source;
        this.tooLong = tooLong;
    }

    @Nonnull
    @Override
    public final Iterator<T> iterator() {
        return source.get();
    }

    /**
     * Streams the items. The stream loads pages only while something reads it, so {@code limit} and {@code findFirst}
     * avoid requests.
     *
     * @return the stream
     */
    @Nonnull
    public final Stream<T> stream() {
        return StreamSupport.stream(spliterator(), false);
    }

    /**
     * Loads every page.
     *
     * @return all items, in a list that cannot change
     * @throws UnsupportedOperationException
     *             if GitHub has too many items to load them all, as for {@link GitHub#publicRepositories()}
     */
    @Nonnull
    public final List<T> toList() {
        if (tooLong) {
            throw new UnsupportedOperationException(
                    "GitHub has too many of these to load them all. Use stream().limit(n), or stop a loop when you have enough.");
        }
        return stream().toList();
    }
}
