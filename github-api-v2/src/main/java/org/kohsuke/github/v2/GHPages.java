package org.kohsuke.github.v2;

import java.util.Iterator;
import java.util.function.Supplier;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * Pages of a list. Loop over it to get the pages, or over {@link #items()} to get what is on them.
 *
 * @param <T>
 *            the type of the items
 */
public final class GHPages<T> extends PagedIterable<GHPage<T>> {

    private final Supplier<Iterator<GHPage<T>>> pages;

    GHPages(Supplier<Iterator<GHPage<T>>> pages) {
        this(pages, false);
    }

    GHPages(Supplier<Iterator<GHPage<T>>> pages, boolean tooLong) {
        super(pages, tooLong);
        this.pages = pages;
    }

    /**
     * Gets the items on these pages. Sends no request: each page loads when you reach it.
     *
     * @return the items
     */
    @CheckReturnValue
    @Nonnull
    public PagedIterable<T> items() {
        return new PagedIterable<>(() -> PageSource.items(pages.get()), tooLong);
    }
}
