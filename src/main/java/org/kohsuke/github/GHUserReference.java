package org.kohsuke.github;

import java.util.Optional;

/**
 * The address of a user, an organization or a bot. A reference holds only an address. Getting one sends no request, so
 * it does not show that the object exists.
 */
public class GHUserReference extends GHReference {

    GHUserReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Gets the organization with the same login. It exists only if {@link GHUserSummary#getType()} is
     * {@code ORGANIZATION}. Sends no request.
     *
     * @return the reference
     */
    public GHOrganizationReference organization() {
        return new GHOrganizationReference(root(), endpoint().asOrganization());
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
     * Gets the public repositories of the user. Sends no request.
     *
     * @return the repositories
     */
    public GHUserRepositories repositories() {
        return new GHUserRepositories(endpoint().child("repos"));
    }
}
