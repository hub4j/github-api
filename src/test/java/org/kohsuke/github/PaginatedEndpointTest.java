package org.kohsuke.github;

import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnector;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.internal.GitHubPageArrayAdapter;
import org.kohsuke.github.internal.PaginatedEndpoint;
import org.kohsuke.github.internal.PaginatedEndpointItems;
import org.kohsuke.github.internal.PaginatedEndpointPages;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * The Class PaginatedEndpointTest.
 *
 * @author Liam Newman
 */
public class PaginatedEndpointTest extends AbstractGitHubWireMockTest {

    private static GitHub connectTo(String responseBody, List<String> requests) throws IOException {
        GitHubConnector connector = request -> {
            requests.add(request.method() + " " + request.url());
            return new GitHubConnectorResponse.ByteArrayResponse(request, 200, Map.of()) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(responseBody.getBytes(StandardCharsets.UTF_8));
                }
            };
        };
        return new GitHubBuilder().withConnector(connector).build();
    }

    /**
     * Create default PaginatedEndpointTest instance
     */
    public PaginatedEndpointTest() {
    }

    /**
     * Test
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void peekNullShouldThrow() throws IOException {
        var page = new GitHubPageArrayAdapter<>(new Object[]{});
        var pageType = (Class<GitHubPageArrayAdapter<Object>>) page.getClass();

        // calling next
        var emptyPages = new PaginatedEndpointPages<>(pageType, page);
        var emptyPageItems = emptyPages.next().getItems();
        assertThat(emptyPageItems.length, equalTo(0));
        assertThat(emptyPages.hasNext(), equalTo(false));
        // Calling next when hasNext() is false, throws.
        assertThrows(NoSuchElementException.class, () -> emptyPages.next());

        // Calling items.next() on an empty result should throw.
        var items = new PaginatedEndpointItems<>(new PaginatedEndpointPages<>(pageType, page));
        assertThat(items.hasNext(), equalTo(false));
        assertThrows(NoSuchElementException.class, () -> items.next());
    }

    /**
     * Test
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testDeprecatedNextPage() throws IOException {
        var page = new GitHubPageArrayAdapter<>(new Object[]{ 1, 2, 3 });
        var pageType = (Class<GitHubPageArrayAdapter<Object>>) page.getClass();

        var items = new PaginatedEndpointItems<>(new PaginatedEndpointPages<>(pageType, page));
        assertThat(items.next(), equalTo(1));
        // Current Page on a partially read page should return full page
        var itemsPage = items.getCurrentPage().getItems();
        assertThat(itemsPage.length, equalTo(3));

        var partialPage = items.nextPage();
        // Next Page on a partially read page should return
        assertThat(partialPage.size(), equalTo(2));
        assertThrows(NoSuchElementException.class, () -> items.next());
        assertThrows(NoSuchElementException.class, () -> items.nextPage());
    }

    /**
     * Test
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testIterators() throws IOException {
        var page = new GitHubPageArrayAdapter<>(new Object[]{ 1, 2, 3 });

        var endpoint = PaginatedEndpoint.fromSinglePage(page, Object.class);

        // Removed Iterable<Item> from PaginatedEndpoint for simplicity.
        // Can be added later if desired, swap in this line to cover iterator() method.
        // var iterator = endpoint.iterator();
        var iterator = endpoint.items();

        assertThat(iterator.next(), equalTo(1));
        assertThat(iterator.next(), equalTo(2));
        assertThat(iterator.next(), equalTo(3));
        assertThat(iterator.hasNext(), equalTo(false));

        var pagedIterator = new PagedIterator<>(endpoint.items());
        assertThat(pagedIterator.next(), equalTo(1));
        var nextPage = pagedIterator.nextPage();
        assertThat(nextPage.size(), equalTo(2));
        assertThat(iterator.hasNext(), equalTo(false));
    }

    /**
     * Test
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testNextPageError() throws IOException {
        var page = new GitHubPageArrayAdapter<>(new Object[]{}) {
            @Override
            public Object[] getItems() {
                throw new GHException("outer", new Exception("inner"));
            }
        };

        var pageIo = new GitHubPageArrayAdapter<>(new Object[]{}) {
            @Override
            public Object[] getItems() {
                throw new GHException("outer", new IOException("inner"));
            }
        };

        final var pages = PaginatedEndpoint.fromSinglePage(page, Object.class).pages();

        var e = assertThrows(GHException.class, () -> pages.finalResponse());
        assertThat(e.getMessage(), equalTo("Final response is not available until after iterator is done."));

        var ex = assertThrows(GHException.class, () -> PaginatedEndpoint.toList(pages, Object.class));
        assertThat(ex.getMessage(), equalTo("outer"));

        final var pagesIo = PaginatedEndpoint.fromSinglePage(pageIo, Object.class).pages();
        var exIo = assertThrows(IOException.class, () -> PaginatedEndpoint.toList(pagesIo, Object.class));
        assertThat(exIo.getMessage(), equalTo("inner"));
    }

    /**
     * A null element in the response is an item, not the end of the data.
     */
    @Test
    public void testNullItemDoesNotEndIteration() {
        var endpoint = PaginatedEndpoint.fromSinglePage(new String[]{ "x", null, "y" }, String.class);

        List<String> items = new ArrayList<>();
        endpoint.items().forEachRemaining(items::add);

        assertThat(items, equalTo(Arrays.asList("x", null, "y")));
    }

    /**
     * Only GET requests can be paginated.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testPaginationRequiresGet() throws IOException {
        List<String> requests = new ArrayList<>();
        var post = connectTo("[]", requests).createRequest().method("POST").withUrlPath("/items");
        requests.clear();

        var e = assertThrows(IllegalArgumentException.class, () -> post.toIterable(String[].class, null));

        assertThat(e.getMessage(), equalTo("Request method \"GET\" is required for page iterator."));
        assertThat(requests, empty());
    }

    /**
     * The response for all pages keeps the status of the last page fetched.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testResponseKeepsFinalStatus() throws IOException {
        var response = connectTo("[\"a\",\"b\"]", new ArrayList<>()).createRequest()
                .withUrlPath("/items")
                .toIterable(String[].class, null)
                .toResponse();

        assertThat(response.statusCode(), equalTo(200));
        assertThat(response.body(), equalTo(new String[]{ "a", "b" }));
    }

    /**
     * Search totals come from the first page fetched, however it was fetched, without sending another request.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testSearchTotalsReuseFirstPage() throws IOException {
        List<String> requests = new ArrayList<>();
        GitHub searchGitHub = connectTo(
                "{\"total_count\":7,\"incomplete_results\":true,\"items\":[{\"login\":\"a\",\"id\":1}]}",
                requests);

        requests.clear();
        var totalsOnly = searchGitHub.searchUsers().q("z").list();
        assertThat(totalsOnly.getTotalCount(), equalTo(7));
        assertThat(totalsOnly.getTotalCount(), equalTo(7));
        assertThat(totalsOnly.isIncomplete(), equalTo(true));
        assertThat(requests, hasSize(1));

        requests.clear();
        var iterated = searchGitHub.searchUsers().q("z").list();
        assertThat(iterated.iterator().next().getLogin(), equalTo("a"));
        assertThat(iterated.getTotalCount(), equalTo(7));
        assertThat(requests, hasSize(1));

        requests.clear();
        var listed = searchGitHub.searchUsers().q("z").list();
        assertThat(listed.toList(), hasSize(1));
        assertThat(listed.isIncomplete(), equalTo(true));
        assertThat(requests, hasSize(1));
    }
}
