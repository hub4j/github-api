package org.kohsuke.github;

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
    public GHCodeSearch code() {
        return new GHCodeSearch(new GHEndpoint(root, "/search/code"));
    }

    /**
     * Gets the search for issues and pull requests. Sends no request.
     *
     * @return the search
     */
    public GHIssueSearch issues() {
        return new GHIssueSearch(new GHEndpoint(root, "/search/issues"));
    }
}
