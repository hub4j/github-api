package org.kohsuke.github.v2;

/**
 * Says which items to list, and how many of them each request loads.
 *
 * @param <S>
 *            the concrete query type, which every setter returns
 */
public abstract class GHQuery<S extends GHQuery<S>> extends GHOptions<S> {

    /** GitHub allows no more, and larger pages need fewer requests. */
    static final int MAX_PAGE_SIZE = 100;

    static final String PAGE_SIZE = "per_page";

    static int checkPageSize(int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be from 1 to " + MAX_PAGE_SIZE + ", not " + size);
        }
        return size;
    }

    GHQuery() {
    }

    /**
     * Sets how many items each request loads. This changes the number of requests, not the number of items. Without it,
     * {@link GitHub#getDefaultPageSize()} applies.
     *
     * @param size
     *            from 1 to 100
     * @return this query
     */
    public final S pageSize(int size) {
        return put(PAGE_SIZE, checkPageSize(size));
    }
}
