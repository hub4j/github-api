package org.kohsuke.github;

import java.io.IOException;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.function.IntFunction;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import javax.annotation.Nonnull;

/**
 * Items that load one page at a time, as the caller reaches them. Named {@code PagedIterable} in the 2.x package.
 * <p>
 * Every loop, {@link #stream()} and {@link #toList()} sends its requests again. Keep the list if you need it twice.
 *
 * @param <T>
 *            the type of the items
 */
public final class PagedIterableV2<T> implements Iterable<T> {

    private static final class ConvertingIterator<T> implements Iterator<T> {
        private final Iterator<T> pages;

        ConvertingIterator(Iterator<T> pages) {
            this.pages = pages;
        }

        @Override
        public boolean hasNext() {
            try {
                return pages.hasNext();
            } catch (GHException e) {
                throw unwrap(e);
            }
        }

        @Override
        public T next() {
            try {
                return pages.next();
            } catch (GHException e) {
                throw unwrap(e);
            }
        }
    }

    private static final int MAX_PAGE_SIZE = 100;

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
    public static <T> PagedIterableV2<T> of(@Nonnull Collection<? extends T> items) {
        List<T> copy = List.copyOf(items);
        return new PagedIterableV2<>(pageSize -> copy, 0);
    }

    /** The paging code wraps the cause, which hides the status from the caller. */
    private static GHException unwrap(GHException e) {
        return e.getCause() instanceof IOException ? GHEndpoint.convert((IOException) e.getCause()) : e;
    }

    private final Iterable<T> pages;

    private final IntFunction<Iterable<T>> source;

    /**
     * @param source
     *            prepares the pages for a page size, where 0 means GitHub's default
     */
    PagedIterableV2(IntFunction<Iterable<T>> source, int pageSize) {
        this.source = source;
        this.pages = source.apply(pageSize);
    }

    @Nonnull
    @Override
    public Iterator<T> iterator() {
        return new ConvertingIterator<>(pages.iterator());
    }

    /**
     * Sets how many items each request loads. This changes the number of requests, not the number of items.
     *
     * @param size
     *            from 1 to 100
     * @return the same items with the new page size. This instance stays as it is.
     */
    @Nonnull
    public PagedIterableV2<T> pageSize(int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be from 1 to " + MAX_PAGE_SIZE + ", not " + size);
        }
        return new PagedIterableV2<>(source, size);
    }

    /**
     * Streams the items. The stream loads pages only while something reads it, so {@code limit} and {@code findFirst}
     * avoid requests.
     *
     * @return the stream
     */
    @Nonnull
    public Stream<T> stream() {
        return StreamSupport.stream(spliterator(), false);
    }

    /**
     * Loads every page.
     *
     * @return all items, in a list that cannot change
     */
    @Nonnull
    public List<T> toList() {
        return stream().toList();
    }
}
