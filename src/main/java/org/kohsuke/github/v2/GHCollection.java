package org.kohsuke.github.v2;

import javax.annotation.Nonnull;

/**
 * Things of one kind that belong together, such as the labels of a repository. Getting this object sends no request.
 *
 * @param <T>
 *            the type of the items
 */
public abstract class GHCollection<T> {

    private final PagedQuery<T> all;

    /**
     * @param all
     *            what GitHub lists when nobody asks for anything else
     */
    GHCollection(PagedQuery<T> all) {
        this.all = all;
    }

    /**
     * Gets the items that GitHub lists by default. Sends no request: each page loads when you reach it.
     *
     * @return the items
     */
    @Nonnull
    public PagedIterable<T> items() {
        return all;
    }

    /**
     * Gets the items one page at a time, from the first to the last. Sends no request: each page loads when you reach
     * it. There is always a first page, which can be empty.
     *
     * @return the pages
     */
    @Nonnull
    public GHPages<T> pages() {
        return all.pages(1);
    }

    /**
     * Gets the items one page at a time, from one page to the last. Sends no request: each page loads when you reach
     * it.
     *
     * @param from
     *            the number of the first page to load, starting at 1. A page after the last one is empty.
     * @return the pages
     */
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
