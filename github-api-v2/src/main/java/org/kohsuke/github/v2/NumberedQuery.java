package org.kohsuke.github.v2;

import java.util.Collection;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * The items that match a query, from a list whose pages have numbers. So a caller can start at any page or read only
 * one.
 *
 * @param <T>
 *            the type of the items
 */
public class NumberedQuery<T> extends PagedQuery<T> {

    /**
     * Wraps items that are already there, for tests. All of them are on the first page.
     *
     * @param <T>
     *            the type of the items
     * @param items
     *            the items
     * @return a result that sends no requests
     */
    @Nonnull
    public static <T> NumberedQuery<T> of(@Nonnull Collection<? extends T> items) {
        return new NumberedQuery<>(PageSource.<T, GHPage<T>>of(items, GHPage::new));
    }

    private final PageSource<T, GHPage<T>> source;

    NumberedQuery(PageSource<T, GHPage<T>> source) {
        super(source.pages(1));
        this.source = source;
    }

    /**
     * Gets the items one page at a time, from one page to the last. Sends no request: each page loads when you reach
     * it.
     *
     * @param from
     *            the number of the first page to load, starting at 1. A page after the last one is empty.
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHPages<T> pages(int from) {
        return new GHPages<>(source.pages(from));
    }

    /**
     * Gets the items one page at a time, from one page to another. Sends no request: each page loads when you reach it.
     *
     * @param from
     *            the number of the first page to load, starting at 1. A page after the last one is empty.
     * @param to
     *            the number of the last page to load. There can be fewer pages.
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHPages<T> pages(int from, int to) {
        return new GHPages<>(source.pages(from, to));
    }

    /**
     * Reads one page. Sends one request.
     *
     * @param number
     *            the number of the page, starting at 1
     * @return the page, which is empty after the last one
     */
    @Nonnull
    public GHPage<T> readPage(int number) {
        return source.readPage(number);
    }
}
