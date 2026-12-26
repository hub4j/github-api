package org.kohsuke.github;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The address of an issue. A reference holds only an address. Getting one sends no request, so it does not show that
 * the object exists.
 */
public class GHIssueReference extends GHReference {

    GHIssueReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Closes the issue. Sends one request.
     *
     * @return the issue after the change. This instance stays as it is.
     */
    public GHIssueV2 close() {
        return update(options -> options.state(GHIssueStateV2.CLOSED));
    }

    /**
     * Gets one comment. Sends no request.
     *
     * @param id
     *            the id
     * @return the reference
     */
    public GHIssueCommentReference comment(long id) {
        return new GHIssueCommentReference(root(), endpoint().sibling("comments", id));
    }

    /**
     * Gets the comments. Sends no request.
     *
     * @return the comments
     */
    public GHIssueComments comments() {
        return new GHIssueComments(endpoint().child("comments"));
    }

    /**
     * Gets this issue without its data. Sends no request.
     *
     * @return the reference
     */
    public GHIssueReference issue() {
        return new GHIssueReference(root(), endpoint());
    }

    /**
     * Gets the labels, to list or change them. Sends no request.
     *
     * @return the labels
     */
    public GHIssueLabels labels() {
        return new GHIssueLabels(endpoint().child("labels"));
    }

    /**
     * Gets the pull request with the same number. It exists only if {@link GHIssueV2#isPullRequest()}. Sends no
     * request.
     *
     * @return the reference
     */
    public GHPullRequestReference pullRequest() {
        return new GHPullRequestReference(root(), endpoint().inSameRepository("pulls"));
    }

    /**
     * Reads the issue as it is now, with all its fields. Sends one request.
     *
     * @return the issue
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHIssueV2 read() {
        return endpoint().read(GHIssueV2.class);
    }

    /**
     * Reads the issue if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the issue is missing, when its parent is missing, and when the credentials do
     * not allow access.
     *
     * @return the issue, or empty if it is not found or not visible
     */
    public Optional<GHIssueV2> readOptional() {
        return endpoint().readOptional(GHIssueV2.class);
    }

    /**
     * Changes the issue. Sends one request, whatever the number of values.
     *
     * @param options
     *            the values to change, as a lambda or as {@link GHIssueUpdateOptions}
     * @return the issue after the change. This instance stays as it is.
     */
    public GHIssueV2 update(Consumer<GHIssueUpdateOptions> options) {
        return endpoint().patch(GHIssueV2.class, GHOptions.fill(new GHIssueUpdateOptions(), options));
    }
}
