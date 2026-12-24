package org.kohsuke.github;

import java.io.IOException;
import java.util.List;
import java.util.Set;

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

    private final PaginatedEndpoint<? extends GitHubPage<T>, T> paginatedEndpoint;

    /**
     * Instantiates a new git hub page contents iterable.
     */
    <Page extends GitHubPage<T>> PagedIterable(PaginatedEndpoint<Page, T> paginatedEndpoint) {
        this.paginatedEndpoint = paginatedEndpoint;
    }

    @Nonnull
    public final PagedIterator<T> iterator() {
        return new PagedIterator<>(items());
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
        return paginatedEndpoint.toArray();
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
        return paginatedEndpoint.toList();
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
        return paginatedEndpoint.toSet();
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
        paginatedEndpoint.withPageSize(size);
        return this;
    }

    PaginatedEndpointItems<? extends GitHubPage<T>, T> items() {
        return paginatedEndpoint.items();
    }

    PaginatedEndpointPages<? extends GitHubPage<T>, T> pages() {
        return paginatedEndpoint.pages();
    }

    GitHubResponse<T[]> toResponse() throws IOException {
        return paginatedEndpoint.toResponse();
    }
}
