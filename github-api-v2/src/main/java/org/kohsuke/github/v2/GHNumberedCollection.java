package org.kohsuke.github.v2;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * A collection whose pages have numbers, so a caller can start at any page or read only one.
 *
 * @param <T>
 *            the type of the items
 */
public abstract class GHNumberedCollection<T> extends GHCollection<T> {

    private final NumberedQuery<T> all;

    GHNumberedCollection(NumberedQuery<T> all) {
        super(all);
        this.all = all;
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
        return all.pages(from);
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
        return all.pages(from, to);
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
        return all.readPage(number);
    }
}
