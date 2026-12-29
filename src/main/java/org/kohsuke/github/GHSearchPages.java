package org.kohsuke.github;

import java.util.Iterator;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

/**
 * Pages of search results. Loop over it to get the pages, or over {@link #items()} to get what is on them.
 *
 * @param <T>
 *            the type of the results
 */
public final class GHSearchPages<T> extends PagedIterableV2<GHSearchPage<T>> {

    private final Supplier<Iterator<GHSearchPage<T>>> pages;

    GHSearchPages(Supplier<Iterator<GHSearchPage<T>>> pages) {
        super(pages);
        this.pages = pages;
    }

    /**
     * Gets the results on these pages. Sends no request: each page loads when you reach it.
     *
     * @return the results
     */
    @Nonnull
    public PagedIterableV2<T> items() {
        return new PagedIterableV2<>(() -> PageSource.items(pages.get()));
    }
}
