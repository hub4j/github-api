package org.kohsuke.github.v2;

/**
 * Optional values when you enable auto-merge. GitHub uses them later, when it merges the pull request.
 */
public class GHPullRequestAutoMergeOptions extends GHOptions<GHPullRequestAutoMergeOptions> {

    /**
     * Creates options with nothing set.
     */
    public GHPullRequestAutoMergeOptions() {
    }

    /**
     * Sets the email address of the author of the merge commit.
     *
     * @param email
     *            the address
     * @return these options
     */
    public GHPullRequestAutoMergeOptions authorEmail(String email) {
        return put("authorEmail", email);
    }

    /**
     * Enables auto-merge only if the head branch is still at this commit. Otherwise GitHub refuses.
     *
     * @param sha
     *            the SHA, for example from {@link GHPullRequestBranch#getSha()}
     * @return these options
     */
    public GHPullRequestAutoMergeOptions expectedHeadSha(String sha) {
        return put("expectedHeadOid", sha);
    }

    /**
     * Sets the text below the title of the merge commit.
     *
     * @param message
     *            the text
     * @return these options
     */
    public GHPullRequestAutoMergeOptions message(String message) {
        return put("commitBody", message);
    }

    /**
     * Sets how to merge. Without this, GitHub adds a merge commit.
     *
     * @param method
     *            the method
     * @return these options
     */
    public GHPullRequestAutoMergeOptions method(GHMergeMethod method) {
        return put("mergeMethod", toUpperCase(method));
    }

    /**
     * Sets the title of the merge commit.
     *
     * @param title
     *            the title
     * @return these options
     */
    public GHPullRequestAutoMergeOptions title(String title) {
        return put("commitHeadline", title);
    }

    @Override
    GHPullRequestAutoMergeOptions newInstance() {
        return new GHPullRequestAutoMergeOptions();
    }
}
