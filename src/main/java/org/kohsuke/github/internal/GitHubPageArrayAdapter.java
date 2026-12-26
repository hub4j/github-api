package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Represents a page of results
 *
 * @author Kohsuke Kawaguchi
 * @param <I>
 *            the generic type
 */
@SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Internal class, pages are not copied")
public class GitHubPageArrayAdapter<I> implements GitHubPage<I> {

    private final I[] items;

    /**
     * Creates a page from an array.
     *
     * @param items
     *            the items
     */
    public GitHubPageArrayAdapter(I[] items) {
        this.items = items;
    }

    public I[] getItems() {
        return items;
    }
}
