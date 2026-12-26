package org.kohsuke.github;

import java.util.Optional;

/**
 * The address of an organization. A reference holds only an address. Getting one sends no request, so it does not show
 * that the object exists.
 */
public class GHOrganizationReference extends GHReference {

    GHOrganizationReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Reads the organization as it is now, with all its fields. Sends one request.
     *
     * @return the organization
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHOrganizationV2 read() {
        return endpoint().read(GHOrganizationV2.class);
    }

    /**
     * Reads the organization if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the organization is missing, when its parent is missing, and when the
     * credentials do not allow access.
     *
     * @return the organization, or empty if it is not found or not visible
     */
    public Optional<GHOrganizationV2> readOptional() {
        return endpoint().readOptional(GHOrganizationV2.class);
    }

    /**
     * Gets the repositories that the organization owns, including private ones that the credentials can see. Sends no
     * request.
     *
     * @return the repositories
     */
    public GHOrganizationRepositories repositories() {
        return new GHOrganizationRepositories(endpoint().child("repos"));
    }
}
