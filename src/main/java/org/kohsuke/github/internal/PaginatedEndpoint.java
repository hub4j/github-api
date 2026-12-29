package org.kohsuke.github.internal;

import org.kohsuke.github.GHException;
import org.kohsuke.github.GitHubRequest;

import java.io.IOException;
import java.lang.reflect.Array;
import java.util.*;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

/**
 * {@link PaginatedEndpoint} implementation that take a {@link Consumer} that initializes all the items on each page as
 * they are retrieved.
 *
 * {@link PaginatedEndpoint} is immutable and thread-safe, but the iterator returned from {@link #pages()} is not. Any
 * one instance of iterator should only be called from a single thread.
 *
 * @author Liam Newman
 * @param <Item>
 *            the type of items on each page
 */
public class PaginatedEndpoint<Page extends GitHubPage<Item>, Item> {

    /**
     * An endpoint with one page that is already loaded.
     *
     * @param <P>
     *            the type of each page
     * @param <I>
     *            the type of each item
     */
    public static class SinglePageEndpoint<P extends GitHubPage<I>, I> extends PaginatedEndpoint<P, I> {
        private final P page;

        SinglePageEndpoint(P page, Class<I> itemType) {
            super(null, null, (Class<P>) page.getClass(), itemType, null);
            this.page = page;
        }

        @Nonnull
        @Override
        public PaginatedEndpointPages<P, I> pages() {
            return PaginatedEndpointPages.fromSinglePage(pageType, page);
        }

    }

    /**
     * Creates an endpoint from items that are already loaded.
     *
     * @param <I>
     *            the type of each item
     * @param array
     *            the items
     * @param itemType
     *            the type of each item
     * @return the endpoint
     */
    public static <I> PaginatedEndpoint<GitHubPageArrayAdapter<I>, I> fromSinglePage(I[] array, Class<I> itemType) {
        return fromSinglePage(new GitHubPageArrayAdapter<>(array), itemType);
    }

    /**
     * Creates an endpoint from a page that is already loaded.
     *
     * @param <P>
     *            the type of each page
     * @param <I>
     *            the type of each item
     * @param page
     *            the page
     * @param itemType
     *            the type of each item
     * @return the endpoint
     */
    public static <P extends GitHubPage<I>, I> PaginatedEndpoint<P, I> fromSinglePage(P page, Class<I> itemType) {
        return new SinglePageEndpoint<>(page, itemType);
    }

    /**
     * Creates an endpoint that returns each page as a JSON array.
     *
     * @param <I>
     *            the type of each item
     * @param client
     *            the client that sends requests
     * @param request
     *            the request for the first page
     * @param receiverType
     *            the array type to read each page into
     * @param itemInitializer
     *            called with each item before it is returned, or null
     * @return the endpoint
     */
    public static <I> PaginatedEndpoint<GitHubPage<I>, I> ofArrayEndpoint(GitHubClient client,
            GitHubRequest request,
            Class<I[]> receiverType,
            Consumer<I> itemInitializer) {
        Class<I> itemType = (Class<I>) receiverType.getComponentType();
        return new PaginatedArrayEndpoint<I>(client, request, receiverType, itemType, itemInitializer);
    }

    /**
     * Eagerly walk {@link Iterator} of {@link GitHubPage} and return the result in an array.
     *
     * @param <I>
     *            the type of each item
     * @param pageIterator
     *            the {@link Iterator} of {@link GitHubPage} to read
     * @param itemType
     *            the type of each item
     * @return an array of all elements from the {@link Iterator} of pages
     * @throws IOException
     *             if an I/O exception occurs.
     */
    public static <I> List<I> toList(final Iterator<? extends GitHubPage<I>> pageIterator, Class<I> itemType)
            throws IOException {
        try {
            ArrayList<I> pageList = new ArrayList<>();
            pageIterator.forEachRemaining(page -> {
                pageList.addAll(Arrays.asList(page.getItems()));
            });
            return pageList;
        } catch (GHException e) {
            // if there was an exception inside the iterator it is wrapped as a GHException
            // if the wrapped exception is an IOException, throw that
            if (e.getCause() instanceof IOException) {
                throw (IOException) e.getCause();
            } else {
                throw e;
            }
        }
    }

    /**
     * The client that sends requests.
     */
    protected final GitHubClient client;
    /**
     * Called with each item before it is returned, or null.
     */
    protected final Consumer<Item> itemInitializer;

    /**
     * The type of each item.
     */
    protected final Class<Item> itemType;

    private Consumer<? super Page> pageListener;
    /**
     * Page size. 0 is default.
     */
    protected int pageSize = 0;

    /**
     * The type of each page.
     */
    protected final Class<Page> pageType;

    /**
     * The request for the first page.
     */
    protected final GitHubRequest request;

    /**
     * Instantiates a new git hub page contents iterable.
     *
     * @param client
     *            the client
     * @param request
     *            the request
     * @param pageType
     *            the receiver type
     * @param itemType
     *            the type of each item
     * @param itemInitializer
     *            the item initializer
     */
    public PaginatedEndpoint(GitHubClient client,
            GitHubRequest request,
            Class<Page> pageType,
            Class<Item> itemType,
            Consumer<Item> itemInitializer) {
        this.client = client;
        this.request = request;
        this.pageType = pageType;
        this.itemType = itemType;
        this.itemInitializer = itemInitializer;
    }

    /**
     * Iterates over items, fetching pages as needed.
     *
     * @return a new iterator
     */
    @Nonnull
    public final PaginatedEndpointItems<Page, Item> items() {
        return new PaginatedEndpointItems<>(this.pages());
    }

    /**
     * Iterates over pages, fetching each one as needed.
     *
     * @return a new iterator
     */
    @Nonnull
    public PaginatedEndpointPages<Page, Item> pages() {
        return new PaginatedEndpointPages<>(client, pageType, request, pageSize, itemInitializer)
                .withPageListener(pageListener);
    }

    /**
     * Sets a listener to call with each page fetched by any iterator from {@link #pages()} or {@link #items()}.
     *
     * @param listener
     *            the listener
     */
    public final void setPageListener(Consumer<? super Page> listener) {
        this.pageListener = listener;
    }

    /**
     * Eagerly walk {@link Iterable} and return the result in an array.
     *
     * @return the list
     * @throws IOException
     *             if an I/O exception occurs.
     */
    @Nonnull
    public final Item[] toArray() throws IOException {
        return toList().toArray((Item[]) Array.newInstance(itemType, 0));
    }

    /**
     * Eagerly walk {@link Iterable} and return the result in a list.
     *
     * @return the list
     * @throws IOException
     *             if an I/O Exception occurs
     */
    @Nonnull
    public final List<Item> toList() throws IOException {
        return Collections.unmodifiableList(toList(pages(), itemType));
    }

    /**
     * Eagerly walk {@link Iterable} and return the result in a {@link GitHubResponse} containing an array of {@code T}
     * items.
     *
     * @return the last response with an array containing all the results from all pages.
     * @throws IOException
     *             if an I/O exception occurs.
     */
    @Nonnull
    public final GitHubResponse<Item[]> toResponse() throws IOException {
        PaginatedEndpointPages<Page, Item> iterator = pages();
        Item[] items = toList(iterator, itemType).toArray((Item[]) Array.newInstance(itemType, 0));
        GitHubResponse<Page> lastResponse = iterator.finalResponse();
        return new GitHubResponse<>(lastResponse, items);
    }

    /**
     * Eagerly walk {@link Iterable} and return the result in a set.
     *
     * @return the set
     * @throws IOException
     *             if an I/O Exception occurs
     */
    @Nonnull
    public final Set<Item> toSet() throws IOException {
        return Collections.unmodifiableSet(new LinkedHashSet<>(toList()));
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
    public final PaginatedEndpoint<Page, Item> withPageSize(int size) {
        this.pageSize = size;
        return this;
    }
}
