package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The pull requests of one repository. Getting this object sends no request.
 */
public class GHPullRequests {

    private final GHEndpoint endpoint;

    GHPullRequests(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a pull request. Sends one request.
     *
     * @param title
     *            the title
     * @param head
     *            the branch that has the changes, or {@code owner:branch} for a fork
     * @param base
     *            the branch that receives the changes
     * @return the new pull request
     */
    public GHPullRequestV2 create(String title, String head, String base) {
        return create(title, head, base, options -> {
        });
    }

    /**
     * Creates a pull request. Sends one request.
     *
     * @param title
     *            the title
     * @param head
     *            the branch that has the changes, or {@code owner:branch} for a fork
     * @param base
     *            the branch that receives the changes
     * @param options
     *            the optional values, as a lambda or as {@link GHPullRequestCreateOptions}
     * @return the new pull request
     */
    public GHPullRequestV2 create(String title,
            String head,
            String base,
            Consumer<GHPullRequestCreateOptions> options) {
        return endpoint.post(GHPullRequestV2.class,
                RequestValues.copyOf(GHOptions.fill(new GHPullRequestCreateOptions(), options))
                        .put("title", title)
                        .put("head", head)
                        .put("base", base));
    }

    /**
     * Lists the open pull requests. The first request goes out when you read the first item, and each page loads when
     * you reach it.
     *
     * @return the pull requests
     */
    public PagedIterableV2<GHPullRequestSummary> list() {
        return list(query -> {
        });
    }

    /**
     * Lists the pull requests that match. Later changes to the query do not affect the result.
     *
     * @param query
     *            the filters, as a lambda or as {@link GHPullRequestQuery}
     * @return the pull requests
     */
    public PagedIterableV2<GHPullRequestSummary> list(Consumer<GHPullRequestQuery> query) {
        return endpoint.list(GHPullRequestSummary[].class,
                withHeadOwner(GHOptions.fill(new GHPullRequestQuery(), query)));
    }

    /** Completes a head branch that has no owner. GitHub ignores such a filter. */
    private GHPullRequestQuery withHeadOwner(GHPullRequestQuery query) {
        Object head = query.snapshot().get("head");
        return head == null || head.toString().contains(":")
                ? query
                : query.head(endpoint.repositoryOwner() + ":" + head);
    }
}
