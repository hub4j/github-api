package org.kohsuke.github;

import org.kohsuke.github.internal.GitHubPage;
import org.kohsuke.github.internal.GitHubResponse;
import org.kohsuke.github.internal.PaginatedEndpoint;
import org.kohsuke.github.internal.PaginatedEndpointItems;
import org.kohsuke.github.internal.PaginatedEndpointPages;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * {@link Iterable} that returns {@link PagedIterator}. {@link PagedIterable} is thread-safe but {@link PagedIterator}
 * is not. Any one instance of {@link PagedIterator} should only be called from a single thread.
 *
 * @author Kohsuke Kawaguchi
 * @param <T>
 *            the type of items on each page
 */
public class PagedIterable<T> implements Iterable<T> {

    /** Used only by subclasses outside this library, which have no endpoint. */
    private int pageSize = 0;

    /** Null for subclasses outside this library. They supply items by overriding {@link #_iterator(int)}. */
    @CheckForNull
    private final PaginatedEndpoint<? extends GitHubPage<T>, T> paginatedEndpoint;

    /**
     * Instantiates a new iterable that reads from {@link #_iterator(int)}, which the subclass must override.
     *
     * @deprecated This class is not intended to be extended outside this library. This constructor exists for
     *             compatibility with subclasses written for earlier versions.
     */
    @Deprecated
    public PagedIterable() {
        this.paginatedEndpoint = null;
    }

    /**
     * Instantiates a new git hub page contents iterable.
     */
    <Page extends GitHubPage<T>> PagedIterable(PaginatedEndpoint<Page, T> paginatedEndpoint) {
        this.paginatedEndpoint = paginatedEndpoint;
    }

    /**
     * Iterates over the items, retrieving the given number of items per page.
     *
     * @param pageSize
     *            the page size. Later calls to this instance also use it.
     * @return the paged iterator
     * @deprecated Use {@link #withPageSize(int)} and {@link #iterator()}.
     */
    @Deprecated
    @Nonnull
    public PagedIterator<T> _iterator(int pageSize) {
        // Without this check, a subclass that does not override this method would call itself forever
        endpoint();
        return withPageSize(pageSize).iterator();
    }

    @Nonnull
    public final PagedIterator<T> iterator() {
        return paginatedEndpoint == null ? _iterator(pageSize) : new PagedIterator<>(items());
    }

    /**
     * Eagerly walks all pages and returns the items as an array.
     *
     * @return an array of all items
     * @throws IOException
     *             if an I/O exception occurs.
     */
    @Nonnull
    public T[] toArray() throws IOException {
        return paginatedEndpoint == null ? readAll() : paginatedEndpoint.toArray();
    }

    /**
     * Eagerly walks all pages and returns the items as a list.
     *
     * @return a list of all items
     * @throws IOException
     *             if an I/O exception occurs.
     */
    @Nonnull
    public List<T> toList() throws IOException {
        return paginatedEndpoint == null
                ? Collections.unmodifiableList(Arrays.asList(toArray()))
                : paginatedEndpoint.toList();
    }

    /**
     * Eagerly walks all pages and returns the items as a set.
     *
     * @return a set of all items
     * @throws IOException
     *             if an I/O exception occurs.
     */
    @Nonnull
    public Set<T> toSet() throws IOException {
        return paginatedEndpoint == null
                ? Collections.unmodifiableSet(new LinkedHashSet<>(toList()))
                : paginatedEndpoint.toSet();
    }

    /**
     * Sets the pagination size.
     *
     * <p>
     * When set to non-zero, each API call will retrieve this many entries.
     *
     * @param size
     *            the size
     * @return the paged iterable
     */
    public PagedIterable<T> withPageSize(int size) {
        pageSize = size;
        if (paginatedEndpoint != null) {
            paginatedEndpoint.withPageSize(size);
        }
        return this;
    }

    private PaginatedEndpoint<? extends GitHubPage<T>, T> endpoint() {
        if (paginatedEndpoint == null) {
            throw new UnsupportedOperationException("Subclasses of PagedIterable must override _iterator(int)");
        }
        return paginatedEndpoint;
    }

    /**
     * Reads all items from a subclass's iterator.
     */
    private T[] readAll() throws IOException {
        try {
            PagedIterator<T> iterator = iterator();
            List<T> items = new ArrayList<>();
            do {
                items.addAll(iterator.nextPage());
            } while (iterator.hasNext());
            // The page provides the runtime type of the array
            return items.toArray(Arrays.copyOf(iterator.getCurrentPage().getItems(), 0));
        } catch (GHException e) {
            // Iterators wrap an IOException in a GHException. Throw the original.
            if (e.getCause() instanceof IOException) {
                throw (IOException) e.getCause();
            }
            throw e;
        }
    }

    PaginatedEndpointItems<? extends GitHubPage<T>, T> items() {
        return endpoint().items();
    }

    PaginatedEndpointPages<? extends GitHubPage<T>, T> pages() {
        return endpoint().pages();
    }

    GitHubResponse<T[]> toResponse() throws IOException {
        return endpoint().toResponse();
    }
}
