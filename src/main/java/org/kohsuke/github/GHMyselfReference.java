package org.kohsuke.github;

import java.util.Optional;

/**
 * The address of the user that the credentials belong to. A reference holds only an address. Getting one sends no
 * request, so it does not show that the object exists.
 */
public class GHMyselfReference extends GHReference {

    GHMyselfReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Reads the user as it is now, with all its fields. Sends one request.
     *
     * @return the user
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHUserV2 read() {
        return endpoint().read(GHUserV2.class);
    }

    /**
     * Reads the user if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the user is missing, when its parent is missing, and when the credentials do
     * not allow access.
     *
     * @return the user, or empty if it is not found or not visible
     */
    public Optional<GHUserV2> readOptional() {
        return endpoint().readOptional(GHUserV2.class);
    }

    /**
     * Gets the repositories that this user can access, including private ones. Sends no request.
     *
     * @return the repositories
     */
    public GHMyRepositories repositories() {
        return new GHMyRepositories(endpoint().child("repos"));
    }
}
