package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The public repositories of one user or organization. Getting this object sends no request.
 */
public class GHUserRepositories {

    private final GHEndpoint endpoint;

    GHUserRepositories(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Lists all repositories. The first request goes out when you read the first item, and each page loads when you
     * reach it.
     *
     * @return the repositories
     */
    public PagedIterableV2<GHRepositorySummary> list() {
        return list(query -> {
        });
    }

    /**
     * Lists the repositories that match. Later changes to the query do not affect the result.
     *
     * @param query
     *            the filters, as a lambda or as {@link GHRepositoryQuery}
     * @return the repositories
     */
    public PagedIterableV2<GHRepositorySummary> list(Consumer<GHRepositoryQuery> query) {
        return endpoint.list(GHRepositorySummary[].class, GHOptions.fill(new GHRepositoryQuery(), query));
    }
}
