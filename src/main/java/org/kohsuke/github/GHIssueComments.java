package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The comments on one issue or pull request. Getting this object sends no request.
 */
public class GHIssueComments {

    private final GHEndpoint endpoint;

    GHIssueComments(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a comment. Sends one request.
     *
     * @param body
     *            the text, in Markdown
     * @return the new comment
     */
    public GHIssueCommentV2 create(String body) {
        return endpoint.post(GHIssueCommentV2.class, new RequestValues().put("body", body));
    }

    /**
     * Lists all comments. The first request goes out when you read the first item, and each page loads when you reach
     * it.
     *
     * @return the comments
     */
    public PagedIterableV2<GHIssueCommentV2> list() {
        return list(query -> {
        });
    }

    /**
     * Lists the comments that match. Later changes to the query do not affect the result.
     *
     * @param query
     *            the filters, as a lambda or as {@link GHIssueCommentQuery}
     * @return the comments
     */
    public PagedIterableV2<GHIssueCommentV2> list(Consumer<GHIssueCommentQuery> query) {
        return endpoint.list(GHIssueCommentV2[].class, GHOptions.fill(new GHIssueCommentQuery(), query));
    }
}
