package org.kohsuke.github.v2;

import java.io.IOException;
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

    private static final class ConvertingIterator<T> implements Iterator<T> {
        private final Iterator<T> pages;

        ConvertingIterator(Iterator<T> pages) {
            this.pages = pages;
        }

        @Override
        public boolean hasNext() {
            try {
                return pages.hasNext();
            } catch (org.kohsuke.github.GHException e) {
                throw convert(e);
            }
        }

        @Override
        public T next() {
            try {
                return pages.next();
            } catch (org.kohsuke.github.GHException e) {
                throw convert(e);
            }
        }
    }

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

    /** The paging code wraps the cause, which hides the status from the caller. */
    private static GHException convert(org.kohsuke.github.GHException e) {
        return e.getCause() instanceof IOException cause
                ? GHEndpoint.convert(cause)
                : new GHException(e.getMessage(), e);
    }

    private final Supplier<Iterator<T>> source;

    /**
     * @param source
     *            prepares the requests for one loop, without sending any
     */
    PagedIterable(Supplier<Iterator<T>> source) {
        this.source = source;
    }

    @Nonnull
    @Override
    public final Iterator<T> iterator() {
        return new ConvertingIterator<>(source.get());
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
     */
    @Nonnull
    public final List<T> toList() {
        return stream().toList();
    }
}
