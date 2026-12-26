package org.kohsuke.github;

import java.util.Optional;

/**
 * The address of a commit. It can name a branch or a tag, and then means the latest commit there. A reference holds
 * only an address. Getting one sends no request, so it does not show that the object exists.
 */
public class GHCommitReference extends GHReference {

    GHCommitReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Reads the commit as it is now, with all its fields. Sends one request.
     *
     * @return the commit
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHCommitV2 read() {
        return endpoint().read(GHCommitV2.class);
    }

    /**
     * Reads the commit if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the commit is missing, when its parent is missing, and when the credentials do
     * not allow access.
     *
     * @return the commit, or empty if it is not found or not visible
     */
    public Optional<GHCommitV2> readOptional() {
        return endpoint().readOptional(GHCommitV2.class);
    }
}
