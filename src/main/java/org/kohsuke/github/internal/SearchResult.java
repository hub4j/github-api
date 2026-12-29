package org.kohsuke.github.internal;

import org.kohsuke.github.GitHub;

// TODO: Auto-generated Javadoc
/**
 * Represents the result of a search.
 *
 * @author Kohsuke Kawaguchi
 * @param <T>
 *            the generic type
 */
public abstract class SearchResult<T> implements GitHubPage<T> {

    /** The incomplete results. */
    private boolean incompleteResults;

    /** The total count. */
    private int totalCount;

    public T[] getItems() {
        return getItems(null);
    }

    /**
     * Wraps up the retrieved object and return them. Only called once.
     *
     * @param root
     *            the root
     * @return the items
     */
    public abstract T[] getItems(GitHub root);

    /**
     * Gets the total count.
     *
     * @return the number of results across all pages
     */
    public int getTotalCount() {
        return totalCount;
    }

    /**
     * Reports whether GitHub stopped the search before it finished.
     *
     * @return true if the results are incomplete
     */
    public boolean isIncompleteResults() {
        return incompleteResults;
    }
}
