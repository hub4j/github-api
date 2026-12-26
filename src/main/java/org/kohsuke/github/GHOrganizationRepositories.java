package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The repositories that one organization owns. Getting this object sends no request.
 */
public class GHOrganizationRepositories {

    private final GHEndpoint endpoint;

    GHOrganizationRepositories(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a repository. Sends one request.
     *
     * @param name
     *            the name, without the owner
     * @return the new repository
     */
    public GHRepositoryV2 create(String name) {
        return create(name, options -> {
        });
    }

    /**
     * Creates a repository. Sends one request.
     *
     * @param name
     *            the name, without the owner
     * @param options
     *            the optional values, as a lambda or as {@link GHRepositoryCreateOptions}
     * @return the new repository
     */
    public GHRepositoryV2 create(String name, Consumer<GHRepositoryCreateOptions> options) {
        return endpoint.post(GHRepositoryV2.class,
                RequestValues.copyOf(GHOptions.fill(new GHRepositoryCreateOptions(), options)).put("name", name));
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
     *            the filters, as a lambda or as {@link GHOrganizationRepositoryQuery}
     * @return the repositories
     */
    public PagedIterableV2<GHRepositorySummary> list(Consumer<GHOrganizationRepositoryQuery> query) {
        return endpoint.list(GHRepositorySummary[].class, GHOptions.fill(new GHOrganizationRepositoryQuery(), query));
    }
}
