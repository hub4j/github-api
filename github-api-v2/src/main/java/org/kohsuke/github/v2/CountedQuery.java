package org.kohsuke.github.v2;

import java.util.Collection;

import javax.annotation.Nonnull;

/**
 * The items that match a query, from a list whose pages have numbers and whose total GitHub tells.
 *
 * @param <T>
 *            the type of the items
 */
public final class CountedQuery<T> extends NumberedQuery<T> implements GHCounted {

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
    public static <T> CountedQuery<T> of(@Nonnull Collection<? extends T> items) {
        return new CountedQuery<>(PageSource.<T, GHPage<T>>of(items, GHPage::new));
    }

    private final PageSource<T, GHPage<T>> source;

    CountedQuery(PageSource<T, GHPage<T>> source) {
        super(source);
        this.source = source;
    }

    @Override
    public long readTotalCount() {
        return source.readTotalCount();
    }
}
