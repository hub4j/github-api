package org.kohsuke.github;

import org.kohsuke.github.internal.PaginatedEndpoint;
import org.kohsuke.github.internal.PaginatedEndpointItems;
import org.kohsuke.github.internal.PaginatedEndpointPages;
import org.kohsuke.github.internal.SearchResult;

// TODO: Auto-generated Javadoc
/**
 * {@link PagedIterable} enhanced to report search result specific information.
 *
 * @author Kohsuke Kawaguchi
 * @param <T>
 *            the type parameter
 */
public class PagedSearchIterable<T> extends PagedIterable<T> {

    /**
     * The first page fetched by any iterator. Holds the totals, so reading them does not need another request.
     */
    private SearchResult<T> firstPage;

    private final PaginatedEndpoint<? extends SearchResult<T>, T> searchPaginatedEndpoint;

    /**
     * Instantiates a new paged search iterable.
     */
    <Result extends SearchResult<T>> PagedSearchIterable(PaginatedEndpoint<Result, T> paginatedEndpoint) {
        super(paginatedEndpoint);
        this.searchPaginatedEndpoint = paginatedEndpoint;
        paginatedEndpoint.setPageListener(page -> {
            if (firstPage == null) {
                firstPage = page;
            }
        });
    }

    /**
     * Returns the total number of hit, including the results that's not yet fetched.
     *
     * @return the total count
     */
    public int getTotalCount() {
        return firstPage().getTotalCount();
    }

    /**
     * Is incomplete boolean.
     *
     * @return the boolean
     */
    public boolean isIncomplete() {
        return firstPage().isIncompleteResults();
    }

    /**
     * With page size.
     *
     * @param size
     *            the size
     * @return the paged search iterable
     */
    @Override
    public PagedSearchIterable<T> withPageSize(int size) {
        return (PagedSearchIterable<T>) super.withPageSize(size);
    }

    private SearchResult<T> firstPage() {
        if (firstPage == null) {
            pages().peek();
        }
        return firstPage;
    }

    @Override
    PaginatedEndpointItems<? extends SearchResult<T>, T> items() {
        return new PaginatedEndpointItems<>(pages());
    }

    @Override
    PaginatedEndpointPages<? extends SearchResult<T>, T> pages() {
        return searchPaginatedEndpoint.pages();
    }
}
