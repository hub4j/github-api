package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The issues of one repository. GitHub includes pull requests in lists: see {@link GHIssueV2#isPullRequest()}. Getting
 * this object sends no request.
 */
public class GHIssues {

    private final GHEndpoint endpoint;

    GHIssues(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates an issue. Sends one request.
     *
     * @param title
     *            the title
     * @return the new issue
     */
    public GHIssueV2 create(String title) {
        return create(title, options -> {
        });
    }

    /**
     * Creates an issue. Sends one request.
     *
     * @param title
     *            the title
     * @param options
     *            the optional values, as a lambda or as {@link GHIssueCreateOptions}
     * @return the new issue
     */
    public GHIssueV2 create(String title, Consumer<GHIssueCreateOptions> options) {
        return endpoint.post(GHIssueV2.class,
                RequestValues.copyOf(GHOptions.fill(new GHIssueCreateOptions(), options)).put("title", title));
    }

    /**
     * Lists the open issues and pull requests. The first request goes out when you read the first item, and each page
     * loads when you reach it.
     *
     * @return the issues
     */
    public PagedIterableV2<GHIssueV2> list() {
        return list(query -> {
        });
    }

    /**
     * Lists the issues that match. Later changes to the query do not affect the result.
     *
     * @param query
     *            the filters, as a lambda or as {@link GHIssueQuery}
     * @return the issues
     */
    public PagedIterableV2<GHIssueV2> list(Consumer<GHIssueQuery> query) {
        return endpoint.list(GHIssueV2[].class, GHOptions.fill(new GHIssueQuery(), query));
    }
}
