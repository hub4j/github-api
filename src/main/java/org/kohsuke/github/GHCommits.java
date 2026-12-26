package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The commits of one repository. Getting this object sends no request.
 */
public class GHCommits {

    private final GHEndpoint endpoint;

    GHCommits(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Lists the commits of the default branch. The first request goes out when you read the first item, and each page
     * loads when you reach it.
     *
     * @return the commits
     */
    public PagedIterableV2<GHCommitSummary> list() {
        return list(query -> {
        });
    }

    /**
     * Lists the commits that match. Later changes to the query do not affect the result.
     *
     * @param query
     *            the filters, as a lambda or as {@link GHCommitQuery}
     * @return the commits
     */
    public PagedIterableV2<GHCommitSummary> list(Consumer<GHCommitQuery> query) {
        return endpoint.list(GHCommitSummary[].class, GHOptions.fill(new GHCommitQuery(), query));
    }
}
