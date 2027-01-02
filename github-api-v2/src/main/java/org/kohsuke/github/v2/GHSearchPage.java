package org.kohsuke.github.v2;

import java.util.Collection;
import java.util.List;

/**
 * One page of search results, with what GitHub said about the search as a whole.
 *
 * @param <T>
 *            the type of the results
 */
public final class GHSearchPage<T> extends GHPage<T> {

    private final boolean incomplete;
    private final long totalCount;

    /**
     * Creates a page, for tests.
     *
     * @param totalCount
     *            how many results there are in all
     * @param incomplete
     *            true if GitHub gave up before it had searched everything
     * @param items
     *            the results on this page
     */
    public GHSearchPage(long totalCount, boolean incomplete, Collection<? extends T> items) {
        super(items);
        this.totalCount = totalCount;
        this.incomplete = incomplete;
    }

    GHSearchPage(GHPageData<T> page) {
        this(page.totalCount(), page.incomplete(), List.of(page.getItems()));
    }

    /**
     * Gets how many results there are in all. It can be more than the 1,000 that GitHub returns.
     *
     * @return the count
     */
    public long getTotalCount() {
        return totalCount;
    }

    /**
     * Tells whether GitHub ran out of time. Then results are missing, and the same search can find more later.
     *
     * @return true if GitHub gave up before it had searched everything
     */
    public boolean isIncomplete() {
        return incomplete;
    }
}
