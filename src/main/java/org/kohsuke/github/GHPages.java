package org.kohsuke.github;

import java.util.Iterator;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

/**
 * Pages of a list. Loop over it to get the pages, or over {@link #items()} to get what is on them.
 *
 * @param <T>
 *            the type of the items
 */
public final class GHPages<T> extends PagedIterableV2<GHPage<T>> {

    private final Supplier<Iterator<GHPage<T>>> pages;

    GHPages(Supplier<Iterator<GHPage<T>>> pages) {
        super(pages);
        this.pages = pages;
    }

    /**
     * Gets the items on these pages. Sends no request: each page loads when you reach it.
     *
     * @return the items
     */
    @Nonnull
    public PagedIterableV2<T> items() {
        return new PagedIterableV2<>(() -> PageSource.items(pages.get()));
    }
}
