package org.kohsuke.github.v2;

import java.util.Collection;
import java.util.Iterator;
import java.util.function.Supplier;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * The items that match a query. Loop over it to get the items, or over {@link #pages()} to get them page by page. If
 * the pages have numbers, the query is a {@link NumberedQuery}.
 *
 * @param <T>
 *            the type of the items
 */
public class PagedQuery<T> extends PagedIterable<T> {

    /**
     * Wraps items that are already there, for tests. All of them are on one page.
     *
     * @param <T>
     *            the type of the items
     * @param items
     *            the items
     * @return a result that sends no requests
     */
    @Nonnull
    public static <T> PagedQuery<T> of(@Nonnull Collection<? extends T> items) {
        return new PagedQuery<>(PageSource.<T, GHPage<T>>of(items, GHPage::new).pages(1));
    }

    private final GHPages<T> pages;

    private PagedQuery(Supplier<Iterator<GHPage<T>>> pages, boolean tooLong) {
        super(() -> PageSource.items(pages.get()), tooLong);
        this.pages = new GHPages<>(pages, tooLong);
    }

    /**
     * @param pages
     *            prepares the requests for one loop over all pages, without sending any
     */
    PagedQuery(Supplier<Iterator<GHPage<T>>> pages) {
        this(pages, false);
    }

    /**
     * Gets the items one page at a time, from the first to the last. Sends no request: each page loads when you reach
     * it. There is always a first page, which can be empty.
     *
     * @return the pages
     */
    @CheckReturnValue
    @Nonnull
    public GHPages<T> pages() {
        return pages;
    }

    /** Gets the same items, for a list that nobody can load as a whole. */
    PagedQuery<T> withoutToList() {
        return new PagedQuery<>(pages::iterator, true);
    }
}
