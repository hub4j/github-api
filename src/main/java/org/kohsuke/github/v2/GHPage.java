package org.kohsuke.github.v2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * One page of a list, which GitHub sent as the answer to one request.
 *
 * @param <T>
 *            the type of the items
 */
public class GHPage<T> {

    private final List<T> items;

    /**
     * Creates a page, for tests.
     *
     * @param items
     *            the items on this page
     */
    public GHPage(Collection<? extends T> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    /**
     * Gets the items on this page.
     *
     * @return the items, in a list that cannot change
     */
    public final List<T> getItems() {
        return items;
    }
}
