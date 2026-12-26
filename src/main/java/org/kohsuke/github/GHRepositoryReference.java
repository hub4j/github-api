package org.kohsuke.github;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The address of a repository. A reference holds only an address. Getting one sends no request, so it does not show
 * that the object exists.
 */
public class GHRepositoryReference extends GHReference {

    GHRepositoryReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Gets one commit. Sends no request.
     *
     * @param ref
     *            a SHA, a branch or a tag
     * @return the reference
     */
    public GHCommitReference commit(String ref) {
        return new GHCommitReference(root(), endpoint().child("commits", ref));
    }

    /**
     * Gets the commits. Sends no request.
     *
     * @return the commits
     */
    public GHCommits commits() {
        return new GHCommits(endpoint().child("commits"));
    }

    /**
     * Deletes the repository. Sends one request.
     */
    public void delete() {
        endpoint().delete();
    }

    /**
     * Gets one issue. Sends no request.
     *
     * @param number
     *            the number
     * @return the reference
     */
    public GHIssueReference issue(int number) {
        return new GHIssueReference(root(), endpoint().child("issues", number));
    }

    /**
     * Gets the issues. Sends no request.
     *
     * @return the issues
     */
    public GHIssues issues() {
        return new GHIssues(endpoint().child("issues"));
    }

    /**
     * Gets one label. Sends no request.
     *
     * @param name
     *            the name
     * @return the reference
     */
    public GHLabelReference label(String name) {
        return new GHLabelReference(root(), endpoint().child("labels", name));
    }

    /**
     * Gets the labels. Sends no request.
     *
     * @return the labels
     */
    public GHLabels labels() {
        return new GHLabels(endpoint().child("labels"));
    }

    /**
     * Gets one pull request. Sends no request.
     *
     * @param number
     *            the number
     * @return the reference
     */
    public GHPullRequestReference pullRequest(int number) {
        return new GHPullRequestReference(root(), endpoint().child("pulls", number));
    }

    /**
     * Gets the pull requests. Sends no request.
     *
     * @return the pull requests
     */
    public GHPullRequests pullRequests() {
        return new GHPullRequests(endpoint().child("pulls"));
    }

    /**
     * Reads the repository as it is now, with all its fields. Sends one request.
     *
     * @return the repository
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHRepositoryV2 read() {
        return endpoint().read(GHRepositoryV2.class);
    }

    /**
     * Reads the repository if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the repository is missing, when its parent is missing, and when the credentials
     * do not allow access.
     *
     * @return the repository, or empty if it is not found or not visible
     */
    public Optional<GHRepositoryV2> readOptional() {
        return endpoint().readOptional(GHRepositoryV2.class);
    }

    /**
     * Changes the repository. Sends one request, whatever the number of values.
     *
     * @param options
     *            the values to change, as a lambda or as {@link GHRepositoryUpdateOptions}
     * @return the repository after the change. This instance stays as it is.
     */
    public GHRepositoryV2 update(Consumer<GHRepositoryUpdateOptions> options) {
        return endpoint().patch(GHRepositoryV2.class, GHOptions.fill(new GHRepositoryUpdateOptions(), options));
    }
}
