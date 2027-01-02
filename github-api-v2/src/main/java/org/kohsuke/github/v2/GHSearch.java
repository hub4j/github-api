package org.kohsuke.github.v2;

import javax.annotation.CheckReturnValue;

/**
 * The searches of GitHub. Getting this object sends no request.
 */
public final class GHSearch {

    private final GitHub root;

    GHSearch(GitHub root) {
        this.root = root;
    }

    /**
     * Gets the search for code. Sends no request.
     *
     * @return the search
     */
    @CheckReturnValue
    public GHCodeSearch code() {
        return new GHCodeSearch(new GHEndpoint(root, "/search/code"));
    }

    /**
     * Gets the search for commits. Sends no request.
     *
     * @return the search
     */
    @CheckReturnValue
    public GHCommitSearch commits() {
        return new GHCommitSearch(new GHEndpoint(root, "/search/commits"));
    }

    /**
     * Gets the search for issues and pull requests. Sends no request.
     *
     * @return the search
     */
    @CheckReturnValue
    public GHIssueSearch issues() {
        return new GHIssueSearch(new GHEndpoint(root, "/search/issues"));
    }

    /**
     * Gets the search for repositories. Sends no request.
     *
     * @return the search
     */
    @CheckReturnValue
    public GHRepositorySearch repositories() {
        return new GHRepositorySearch(new GHEndpoint(root, "/search/repositories"));
    }

    /**
     * Gets the search for users and organizations. Sends no request.
     *
     * @return the search
     */
    @CheckReturnValue
    public GHUserSearch users() {
        return new GHUserSearch(new GHEndpoint(root, "/search/users"));
    }
}
