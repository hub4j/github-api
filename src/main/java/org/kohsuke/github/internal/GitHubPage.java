package org.kohsuke.github.internal;

import java.util.Arrays;
import java.util.List;

/**
 * A page of results from GitHub.
 *
 * @param <I>
 *            the type of items on the page.
 */
public interface GitHubPage<I> {
    /**
     * Wraps up the retrieved object and return them. Only called once.
     *
     * @return the items
     */
    I[] getItems();

    /**
     * Gets the items on this page as a list.
     *
     * @return a fixed-size list backed by the array from {@link #getItems()}
     */
    default List<I> getItemsList() {
        return Arrays.asList(this.getItems());
    }
}
