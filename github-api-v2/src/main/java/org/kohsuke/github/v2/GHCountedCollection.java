package org.kohsuke.github.v2;

/**
 * A collection whose pages have numbers and whose total GitHub tells.
 *
 * @param <T>
 *            the type of the items
 */
public abstract class GHCountedCollection<T> extends GHNumberedCollection<T> implements GHCounted {

    private final CountedQuery<T> all;

    GHCountedCollection(CountedQuery<T> all) {
        super(all);
        this.all = all;
    }

    /**
     * Reads how many {@link #items()} there are. Sends one request for the smallest page, whatever the number of items.
     * <p>
     * GitHub limits some lists, and then counts only up to a limit. The description of such a list names the limit.
     *
     * @return the number of items when GitHub answered
     */
    @Override
    public long readTotalCount() {
        return all.readTotalCount();
    }
}
