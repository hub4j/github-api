package org.kohsuke.github.v2;

import java.util.Optional;

/**
 * A repository by its id, which stays the same when someone renames or transfers the repository. This can only read.
 * The repository that it returns has its name, and all the other verbs.
 */
public class GHRepositoryByIdReference extends GHReference {

    GHRepositoryByIdReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Reads the repository as it is now, with all its fields. Sends one request.
     *
     * @return the repository
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHRepository read() {
        return endpoint().read(GHRepository.class);
    }

    /**
     * Reads the repository if it exists. Sends one request. Any other error still throws.
     *
     * @return the repository, or empty if it is not found or not visible
     */
    public Optional<GHRepository> readOptional() {
        return endpoint().readOptional(GHRepository.class);
    }
}
