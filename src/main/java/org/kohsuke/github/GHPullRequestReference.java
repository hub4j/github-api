package org.kohsuke.github;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The address of a pull request. A reference holds only an address. Getting one sends no request, so it does not show
 * that the object exists.
 */
public class GHPullRequestReference extends GHReference {

    GHPullRequestReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Closes the pull request without merging it. Sends one request.
     *
     * @return the pull request after the change. This instance stays as it is.
     */
    public GHPullRequestV2 close() {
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
        return new GHIssueCommentReference(root(), issue().endpoint().sibling("comments", id));
    }

    /**
     * Gets the comments. This leaves out comments on lines of code. Sends no request.
     *
     * @return the comments
     */
    public GHIssueComments comments() {
        return new GHIssueComments(issue().endpoint().child("comments"));
    }

    /**
     * Gets the commits. GitHub returns at most 250. Sends no request.
     *
     * @return the commits
     */
    public GHPullRequestCommits commits() {
        return new GHPullRequestCommits(endpoint().child("commits"));
    }

    /**
     * Gets the issue with the same number. GitHub keeps labels, assignees and comments there. Sends no request.
     *
     * @return the reference
     */
    public GHIssueReference issue() {
        return new GHIssueReference(root(), endpoint().inSameRepository("issues"));
    }

    /**
     * Gets the labels, to list or change them. Sends no request.
     *
     * @return the labels
     */
    public GHIssueLabels labels() {
        return new GHIssueLabels(issue().endpoint().child("labels"));
    }

    /**
     * Merges the pull request with the settings of the repository. Sends one request.
     *
     * @return the result. Call {@link #read()} for the new state.
     */
    public GHPullRequestMergeResult merge() {
        return merge(options -> {
        });
    }

    /**
     * Merges the pull request. Sends one request.
     *
     * @param options
     *            the optional values, as a lambda or as {@link GHPullRequestMergeOptions}
     * @return the result. Call {@link #read()} for the new state.
     */
    public GHPullRequestMergeResult merge(Consumer<GHPullRequestMergeOptions> options) {
        return new GHPullRequestMergeResult(endpoint().child("merge")
                .put(MergeResultRecord.class, GHOptions.fill(new GHPullRequestMergeOptions(), options)));
    }

    /**
     * Reads the pull request as it is now, with all its fields. Sends one request.
     *
     * @return the pull request
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHPullRequestV2 read() {
        return endpoint().read(GHPullRequestV2.class);
    }

    /**
     * Reads the pull request if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the pull request is missing, when its parent is missing, and when the
     * credentials do not allow access.
     *
     * @return the pull request, or empty if it is not found or not visible
     */
    public Optional<GHPullRequestV2> readOptional() {
        return endpoint().readOptional(GHPullRequestV2.class);
    }

    /**
     * Changes the pull request. Sends one request, whatever the number of values.
     *
     * @param options
     *            the values to change, as a lambda or as {@link GHPullRequestUpdateOptions}
     * @return the pull request after the change. This instance stays as it is.
     */
    public GHPullRequestV2 update(Consumer<GHPullRequestUpdateOptions> options) {
        return endpoint().patch(GHPullRequestV2.class, GHOptions.fill(new GHPullRequestUpdateOptions(), options));
    }
}
