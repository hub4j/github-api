package org.kohsuke.github.v2;

import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Knows how to request the pages and the total of one list. It requests nothing until somebody reads the result.
 *
 * @param <T>
 *            the type of the items
 * @param <P>
 *            the type of the pages
 */
final class PageSource<T, P extends GHPage<T>> {

    /** Stops after some pages, before the request for the next one. */
    private static final class FirstPages<P> implements Iterator<P> {
        private int left;
        private final Iterator<P> pages;

        FirstPages(Iterator<P> pages, int count) {
            this.pages = pages;
            this.left = count;
        }

        @Override
        public boolean hasNext() {
            return left > 0 && pages.hasNext();
        }

        @Override
        public P next() {
            if (left == 0) {
                throw new NoSuchElementException();
            }
            P page = pages.next();
            left--;
            return page;
        }
    }

    /** Goes through the items of the pages. It requests a page when the caller asks for its first item. */
    private static final class Items<T> implements Iterator<T> {
        private Iterator<T> items = Collections.emptyIterator();
        private final Iterator<? extends GHPage<T>> pages;

        Items(Iterator<? extends GHPage<T>> pages) {
            this.pages = pages;
        }

        @Override
        public boolean hasNext() {
            while (!items.hasNext() && pages.hasNext()) {
                items = pages.next().getItems().iterator();
            }
            return items.hasNext();
        }

        @Override
        public T next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return items.next();
        }
    }

    private static int checkPage(int page) {
        if (page < 1) {
            throw new IllegalArgumentException("Pages start at 1, not " + page);
        }
        return page;
    }

    static <T> Iterator<T> items(Iterator<? extends GHPage<T>> pages) {
        return new Items<>(pages);
    }

    /** Has all items on its first page, for tests. */
    static <T, P extends GHPage<T>> PageSource<T, P> of(Collection<? extends T> items, Function<List<T>, P> toPage) {
        List<T> copy = List.copyOf(items);
        return new PageSource<>(from -> List.of(toPage.apply(from == 1 ? copy : List.of())).iterator(), copy::size);
    }

    private final IntFunction<Iterator<P>> pages;
    private final LongSupplier total;

    /**
     * @param pages
     *            prepares the pages that start with one number
     * @param total
     *            requests the total
     */
    PageSource(IntFunction<Iterator<P>> pages, LongSupplier total) {
        this.pages = pages;
        this.total = total;
    }

    Iterator<T> items() {
        return items(pages.apply(1));
    }

    Supplier<Iterator<P>> pages(int from) {
        checkPage(from);
        return () -> pages.apply(from);
    }

    Supplier<Iterator<P>> pages(int from, int to) {
        if (to < checkPage(from)) {
            throw new IllegalArgumentException("The last page, " + to + ", is before the first, " + from);
        }
        return () -> new FirstPages<>(pages.apply(from), to - from + 1);
    }

    P readPage(int number) {
        return new PagedIterable<>(pages(number)).iterator().next();
    }

    long readTotalCount() {
        return total.getAsLong();
    }
}
