package org.kohsuke.github;

import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnector;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.internal.GitHubPageArrayAdapter;
import org.kohsuke.github.internal.PaginatedEndpoint;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests the deprecated ways to use {@link PagedIterable} that exist only for compatibility: calling
 * {@link PagedIterable#_iterator(int)}, and extending the class.
 */
public class PagedIterableTest extends AbstractGitHubWireMockTest {

    /** Extends PagedIterable the way projects outside this library do. */
    private static class ExternalIterable extends PagedIterable<String> {
        private final List<Integer> pageSizes = new ArrayList<>();
        private final PaginatedEndpoint<?, String> source;

        ExternalIterable(PaginatedEndpoint<?, String> source) {
            this.source = source;
        }

        ExternalIterable(String... items) {
            this(PaginatedEndpoint.fromSinglePage(items, String.class));
        }

        @Override
        public PagedIterator<String> _iterator(int pageSize) {
            pageSizes.add(pageSize);
            return new PagedIterator<>(source.items());
        }
    }

    private static PaginatedEndpoint<?, String> failingWith(RuntimeException e) {
        return PaginatedEndpoint.fromSinglePage(new GitHubPageArrayAdapter<>(new String[0]) {
            @Override
            public String[] getItems() {
                throw e;
            }
        }, String.class);
    }

    private static List<String> logins(GHOrganization[] organizations) {
        return Arrays.stream(organizations).map(GHOrganization::getLogin).collect(Collectors.toList());
    }

    /**
     * Create default PagedIterableTest instance
     */
    public PagedIterableTest() {
    }

    /**
     * All methods of a subclass read from its own _iterator().
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testExternalSubclass() throws IOException {
        var iterable = new ExternalIterable("a", "b", "a");

        List<String> iterated = new ArrayList<>();
        iterable.forEach(iterated::add);
        assertThat(iterated, contains("a", "b", "a"));
        assertThat(iterable.toList(), contains("a", "b", "a"));
        assertThat(iterable.toSet(), contains("a", "b"));
        // The assignment fails if the runtime type is Object[]
        String[] array = iterable.toArray();
        assertThat(array, arrayContaining("a", "b", "a"));

        assertThat(iterable.pageSizes, everyItem(equalTo(0)));
        assertThat(iterable.withPageSize(5), sameInstance(iterable));
        iterable.iterator();
        assertThat(iterable.pageSizes, hasItem(5));

        assertThat(new ExternalIterable().toArray(), emptyArray());
    }

    /**
     * An I/O failure in a subclass's iterator surfaces as the original IOException, as it does for the library's own
     * iterables.
     */
    @Test
    public void testExternalSubclassErrors() {
        var cause = new IOException("disconnected");
        var ioFailure = new ExternalIterable(failingWith(new GHException("wrapped", cause)));
        assertThat(assertThrows(IOException.class, ioFailure::toList), sameInstance(cause));

        var other = new GHException("no I/O involved");
        var otherFailure = new ExternalIterable(failingWith(other));
        assertThat(assertThrows(GHException.class, otherFailure::toArray), sameInstance(other));
    }

    /**
     * A subclass must say where its items come from.
     */
    @Test
    public void testExternalSubclassMustOverrideIterator() {
        var iterable = new PagedIterable<String>();
        assertThrows(UnsupportedOperationException.class, iterable::iterator);
        assertThrows(UnsupportedOperationException.class, () -> iterable._iterator(1));
        // Internal code never receives such an instance, but it should fail clearly if it does
        assertThrows(UnsupportedOperationException.class, iterable::items);
        assertThrows(UnsupportedOperationException.class, iterable::pages);
        assertThrows(UnsupportedOperationException.class, iterable::toResponse);
    }

    /**
     * A subclass that wraps one of the library's iterables returns the items of every page.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testExternalSubclassReadsAllPages() throws IOException {
        GitHubConnector connector = request -> {
            boolean lastPage = String.valueOf(request.url().getQuery()).contains("since=1");
            String body = lastPage
                    ? "[{\"login\":\"c\",\"id\":3}]"
                    : "[{\"login\":\"a\",\"id\":1},{\"login\":\"b\",\"id\":2}]";
            Map<String, List<String>> headers = lastPage
                    ? Map.of()
                    : Map.of("Link", List.of("<https://api.github.com/organizations?since=1>; rel=\"next\""));
            return new GitHubConnectorResponse.ByteArrayResponse(request, 200, headers) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
                }
            };
        };
        GitHub paged = new GitHubBuilder().withConnector(connector).build();
        var iterable = new PagedIterable<GHOrganization>() {
            @Override
            public PagedIterator<GHOrganization> _iterator(int pageSize) {
                return paged.listOrganizations().iterator();
            }
        };

        assertThat(logins(iterable.toArray()), contains("a", "b", "c"));
        assertThat(logins(iterable.toArray()), equalTo(logins(paged.listOrganizations().toArray())));
        assertThat(iterable.toList(), hasSize(3));
    }

    /**
     * _iterator() requests pages of the given size, for lists and for searches.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testIteratorWithPageSize() throws IOException {
        List<String> requests = new ArrayList<>();
        String[] body = { "[{\"login\":\"a\",\"id\":1}]" };
        GitHubConnector connector = request -> {
            requests.add(request.url().toString());
            return new GitHubConnectorResponse.ByteArrayResponse(request, 200, Map.of()) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(body[0].getBytes(StandardCharsets.UTF_8));
                }
            };
        };
        GitHub paged = new GitHubBuilder().withConnector(connector).build();

        requests.clear();
        assertThat(paged.listOrganizations()._iterator(10).next().getLogin(), equalTo("a"));
        assertThat(requests, contains(endsWith("per_page=10")));

        requests.clear();
        body[0] = "{\"total_count\":1,\"items\":[{\"login\":\"b\",\"id\":2}]}";
        assertThat(paged.searchUsers().q("z").list()._iterator(3).nextPage(), hasSize(1));
        assertThat(requests, contains(containsString("per_page=3")));
    }
}
