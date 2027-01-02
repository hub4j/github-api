package org.kohsuke.github.v2;

/**
 * The JSON of one page, for a list that GitHub sends inside an object together with the total.
 *
 * @param <T>
 *            the type of the items
 */
abstract class GHPageData<T> {

    private final boolean incomplete;
    private final T[] items;
    private final long totalCount;

    GHPageData(long totalCount, boolean incomplete, T[] items) {
        this.totalCount = totalCount;
        this.incomplete = incomplete;
        this.items = items;
    }

    GHPageData(long totalCount, T[] items) {
        this(totalCount, false, items);
    }

    final T[] getItems() {
        return items;
    }

    final boolean incomplete() {
        return incomplete;
    }

    final long totalCount() {
        return totalCount;
    }
}
