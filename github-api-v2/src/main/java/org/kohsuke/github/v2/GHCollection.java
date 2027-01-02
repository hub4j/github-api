package org.kohsuke.github.v2;

import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;

/**
 * Things of one kind that belong together, such as the labels of a repository. Getting this object sends no request.
 * <p>
 * Some collections can only go from the first page to the last, because GitHub names each next page itself. The ones
 * whose pages have numbers are {@link GHNumberedCollection}s.
 *
 * @param <T>
 *            the type of the items
 */
public abstract class GHCollection<T> {

    private final PagedQuery<T> all;

    /**
     * @param all
     *            what GitHub lists when nobody asks for anything else
     */
    GHCollection(PagedQuery<T> all) {
        this.all = all;
    }

    /**
     * Gets the items that GitHub lists by default. Sends no request: each page loads when you reach it.
     *
     * @return the items
     */
    @CheckReturnValue
    @Nonnull
    public PagedIterable<T> items() {
        return all;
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
        return all.pages();
    }
}
