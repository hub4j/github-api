package org.kohsuke.github;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The address of a comment on an issue or a pull request. A reference holds only an address. Getting one sends no
 * request, so it does not show that the object exists.
 */
public class GHIssueCommentReference extends GHReference {

    GHIssueCommentReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Deletes the comment. Sends one request.
     */
    public void delete() {
        endpoint().delete();
    }

    /**
     * Reads the comment as it is now, with all its fields. Sends one request.
     *
     * @return the comment
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHIssueCommentV2 read() {
        return endpoint().read(GHIssueCommentV2.class);
    }

    /**
     * Reads the comment if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the comment is missing, when its parent is missing, and when the credentials do
     * not allow access.
     *
     * @return the comment, or empty if it is not found or not visible
     */
    public Optional<GHIssueCommentV2> readOptional() {
        return endpoint().readOptional(GHIssueCommentV2.class);
    }

    /**
     * Changes the comment. Sends one request, whatever the number of values.
     *
     * @param options
     *            the values to change, as a lambda or as {@link GHIssueCommentUpdateOptions}
     * @return the comment after the change. This instance stays as it is.
     */
    public GHIssueCommentV2 update(Consumer<GHIssueCommentUpdateOptions> options) {
        return endpoint().patch(GHIssueCommentV2.class, GHOptions.fill(new GHIssueCommentUpdateOptions(), options));
    }
}
