package org.kohsuke.github.v2.internal;

import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * Requests the pages of a list one by one. It follows the {@code Link} header from page to page, and always gives the
 * first page, also if that is empty.
 *
 * An iterator belongs to one thread.
 *
 * @author Liam Newman
 * @param <Page>
 *            the type of each page. This is an array if GitHub sends one.
 */
final class PaginatedEndpointPages<Page> implements Iterator<Page> {

    private final GitHubClient client;
    private Page next;

    /** The request that will be sent to get a new response. This will be {@code null} when there are no more pages. */
    private GitHubRequest nextRequest;

    private final Class<Page> pageType;

    PaginatedEndpointPages(GitHubClient client, GitHubRequest request, Class<Page> pageType) {
        if (!"GET".equals(request.method())) {
            throw new IllegalArgumentException("Request method \"GET\" is required for page iterator.");
        }
        this.client = client;
        this.nextRequest = request;
        this.pageType = pageType;
    }

    @Override
    public boolean hasNext() {
        if (next == null && nextRequest != null) {
            GitHubResponse<Page> response = client.sendRequest(nextRequest, nextRequest.parser(pageType));
            next = response.body();
            nextRequest = findNextRequest(response.header("Link"));
        }
        return next != null;
    }

    @Override
    public Page next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        Page result = next;
        next = null;
        return result;
    }

    private GitHubRequest findNextRequest(String link) {
        if (link != null) {
            for (String token : link.split(", ")) {
                if (token.endsWith("rel=\"next\"")) {
                    // found the next page. This should look something like
                    // <https://api.github.com/repos?page=3&per_page=100>; rel="next"
                    return new Requester(client, nextRequest).setRawUrlPath(token.substring(1, token.indexOf('>')))
                            .build();
                }
            }
        }
        return null;
    }
}
