package org.kohsuke.github;

/**
 * The commits of one pull request. Getting this object sends no request.
 */
public class GHPullRequestCommits {

    private final GHEndpoint endpoint;

    GHPullRequestCommits(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Lists all commits. The first request goes out when you read the first item, and each page loads when you reach
     * it.
     *
     * @return the commits
     */
    public PagedIterableV2<GHCommitSummary> list() {
        return endpoint.list(GHCommitSummary[].class, new RequestValues());
    }
}
