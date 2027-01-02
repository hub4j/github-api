package org.kohsuke.github.v2;

import java.util.Collection;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * Search results. GitHub returns at most 1,000 results for a search, and can leave some out if the search takes too
 * long. {@link #pages()} tells you about both.
 *
 * @param <T>
 *            the type of the results
 */
public final class GHSearchResults<T> extends PagedIterable<T> implements GHCounted {

    /**
     * Wraps results that are already there, for tests. All of them are on the first page.
     *
     * @param <T>
     *            the type of the results
     * @param items
     *            the results
     * @return results that send no requests
     */
    @Nonnull
    public static <T> GHSearchResults<T> of(@Nonnull Collection<? extends T> items) {
        return new GHSearchResults<>(
                PageSource.<T, GHSearchPage<T>>of(items, page -> new GHSearchPage<>(items.size(), false, page)));
    }

    private final PageSource<T, GHSearchPage<T>> source;

    GHSearchResults(PageSource<T, GHSearchPage<T>> source) {
        super(() -> PageSource.items(source.pages(1).get()));
        this.source = source;
    }

    /**
     * Gets the results one page at a time, from the first to the last. Sends no request: each page loads when you reach
     * it. There is always a first page, which can be empty.
     *
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHSearchPages<T> pages() {
        return new GHSearchPages<>(source.pages(1));
    }

    /**
     * Gets the results one page at a time, from one page to the last. Sends no request: each page loads when you reach
     * it.
     *
     * @param from
     *            the number of the first page to load, starting at 1. Reading a page beyond the 1,000 results throws a
     *            {@link GHException}.
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHSearchPages<T> pages(int from) {
        return new GHSearchPages<>(source.pages(from));
    }

    /**
     * Gets the results one page at a time, from one page to another. Sends no request: each page loads when you reach
     * it.
     *
     * @param from
     *            the number of the first page to load, starting at 1. Reading a page beyond the 1,000 results throws a
     *            {@link GHException}.
     * @param to
     *            the number of the last page to load. There can be fewer pages.
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHSearchPages<T> pages(int from, int to) {
        return new GHSearchPages<>(source.pages(from, to));
    }

    /**
     * Reads one page. Sends one request.
     *
     * @param number
     *            the number of the page, starting at 1
     * @return the page.
     * @throws GHException
     *             if the page is beyond the 1,000 results that GitHub returns
     */
    @Nonnull
    public GHSearchPage<T> readPage(int number) {
        return source.readPage(number);
    }

    @Override
    public long readTotalCount() {
        return source.readTotalCount();
    }
}
