package org.kohsuke.github.internal;

import org.jetbrains.annotations.NotNull;
import org.kohsuke.github.GHException;
import org.kohsuke.github.GitHubRequest;

import java.io.IOException;
import java.net.URL;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.function.Consumer;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * May be used for any item that has pagination information. Iterates over paginated {@code P} objects (not the items
 * inside the page). Also exposes {@link #finalResponse()} to allow getting a full {@link GitHubResponse<Page>} after
 * iterating completes.
 * <p>
 * Works for array responses, also works for search results which are single instances with an array of items inside.
 * <p>
 * This class is not thread-safe. Any one instance should only be called from a single thread.
 *
 * @author Liam Newman
 * @param <Page>
 *            type of each page (not the items in the page).
 */
public class PaginatedEndpointPages<Page extends GitHubPage<Item>, Item> implements Iterator<Page> {

    /**
     * Creates an iterator over one page that is already loaded.
     *
     * @param <P>
     *            the type of each page
     * @param <I>
     *            the type of each item
     * @param pageType
     *            the type of each page
     * @param page
     *            the page
     * @return the iterator
     */
    public static <P extends GitHubPage<I>, I> PaginatedEndpointPages<P, I> fromSinglePage(Class<P> pageType,
            final P page) {
        return new PaginatedEndpointPages<>(pageType, page);
    }

    /**
     * When done iterating over pages, it is on rare occasions useful to be able to get information from the final
     * response that was retrieved.
     */
    private GitHubResponse<Page> finalResponse = null;
    private final Consumer<Item> itemInitializer;
    /**
     * The page that will be returned when {@link #next()} is called.
     *
     * <p>
     * Will be {@code null} after {@link #next()} is called.
     * </p>
     * <p>
     * Will not be {@code null} after {@link #fetchNext()} is called if a new page was fetched.
     * </p>
     */
    private Page next;
    private Consumer<? super Page> pageListener;

    /**
     * The client that sends requests.
     */
    protected final GitHubClient client;

    /**
     * The request that will be sent when to get a new response page if {@link #next} is {@code null}. Will be
     * {@code null} when there are no more pages to fetch.
     */
    protected GitHubRequest nextRequest;

    /**
     * The type of each page.
     */
    protected final Class<Page> pageType;

    /**
     * Creates an iterator over one page that is already loaded.
     *
     * @param pageType
     *            the type of each page
     * @param page
     *            the page
     */
    public PaginatedEndpointPages(Class<Page> pageType, Page page) {
        this(null, pageType, null, 0, null);
        this.next = page;
    }

    /**
     * Creates an iterator that fetches pages.
     *
     * @param client
     *            the client that sends requests
     * @param pageType
     *            the type of each page
     * @param request
     *            the request for the first page
     * @param pageSize
     *            the number of items per page, or 0 for the default
     * @param itemInitializer
     *            called with each item before it is returned, or null
     */
    public PaginatedEndpointPages(GitHubClient client,
            Class<Page> pageType,
            GitHubRequest request,
            int pageSize,
            Consumer<Item> itemInitializer) {
        this.pageType = pageType;
        this.itemInitializer = itemInitializer;
        this.client = client;

        if (pageSize > 0) {
            GitHubRequestBuilder<?> builder = client.access().toBuilder(request).with("per_page", pageSize);
            request = builder.build();
        }

        this.nextRequest = request;
    }

    /**
     * On rare occasions the final response from iterating is needed.
     *
     * @return the final response of the iterator.
     */
    public GitHubResponse<Page> finalResponse() {
        if (hasNext()) {
            throw new GHException("Final response is not available until after iterator is done.");
        }
        return finalResponse;
    }

    /**
     * {@inheritDoc}
     */
    public boolean hasNext() {
        return peek() != null;
    }

    /**
     * {@inheritDoc}
     */
    @Nonnull
    public Page next() {
        Page result = peek();
        if (result == null)
            throw new NoSuchElementException();
        next = null;
        return result;
    }

    /**
     * Gets the next page without moving past it. Fetches it if needed.
     *
     * @return the next page, or null if there are no more pages
     */
    public Page peek() {
        if (next == null) {
            Page result = fetchNext();
            if (result != null) {
                next = result;
                initializeItems();
                if (pageListener != null) {
                    pageListener.accept(result);
                }
            }
        }
        return next;
    }

    /**
     * Sets a listener to call with each page fetched.
     *
     * @param listener
     *            the listener, or null for none
     * @return this
     */
    public PaginatedEndpointPages<Page, Item> withPageListener(@CheckForNull Consumer<? super Page> listener) {
        this.pageListener = listener;
        return this;
    }

    /**
     * Fetch is called at the start of {@link #hasNext()} or {@link #next()} to fetch another page of data if it is
     * needed.
     * <p>
     * If {@link #next} is not {@code null}, no further action is needed. If {@link #next} is {@code null} and
     * {@link #nextRequest} is {@code null}, there are no more pages to fetch.
     * </p>
     * <p>
     * Otherwise, a new response page is fetched using {@link #nextRequest}. The response is then checked to see if
     * there is a page after it and {@link #nextRequest} is updated to point to it. If there are no pages available
     * after the current response, {@link #nextRequest} is set to {@code null}.
     * </p>
     */
    private Page fetchNext() {
        if (nextRequest == null)
            return null; // no more data to fetch

        Page result;

        URL url = nextRequest.url();
        try {
            GitHubResponse<Page> nextResponse = sendNextRequest();
            assert nextResponse.body() != null;
            result = nextResponse.body();
            updateNextRequest(nextResponse);
        } catch (IOException e) {
            // Iterators do not throw IOExceptions, so we wrap any IOException
            // in a runtime GHException to bubble out if needed.
            throw new GHException("Failed to retrieve " + url, e);
        }
        return result;
    }

    /**
     * This method initializes items with local data after they are fetched. It is up to the implementer to decide what
     * local data to apply.
     *
     */
    private void initializeItems() {
        if (itemInitializer != null) {
            for (Item item : next.getItems()) {
                itemInitializer.accept(item);
            }
        }
    }

    /**
     * Locate the next page from the pagination "Link" tag.
     */
    private void updateNextRequest(GitHubResponse<Page> nextResponse) {
        GitHubRequest result = null;
        String link = nextResponse.header("Link");
        if (link != null) {
            for (String token : link.split(", ")) {
                if (token.endsWith("rel=\"next\"")) {
                    // found the next page. This should look something like
                    // <https://api.github.com/repos?page=3&per_page=100>; rel="next"
                    int idx = token.indexOf('>');
                    result = client.access().toBuilder(nextRequest).setRawUrlPath(token.substring(1, idx)).build();
                    break;
                }
            }
        }
        nextRequest = result;
        if (nextRequest == null) {
            // If this is the last page, keep the response
            finalResponse = nextResponse;
        }
    }

    /**
     * Sends {@link #nextRequest}.
     *
     * @return the response
     * @throws IOException
     *             if the request fails
     */
    @NotNull protected GitHubResponse<Page> sendNextRequest() throws IOException {
        return client.sendRequest(nextRequest,
                (connectorResponse) -> GitHubResponse.parseBody(connectorResponse, pageType));
    }
}
