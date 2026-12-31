package org.kohsuke.github.v2;

import java.time.Duration;

import javax.annotation.CheckReturnValue;

/**
 * A fork that GitHub creates in the background. Its address is known at once, and {@link #await()} returns the
 * repository when it has its commits.
 */
public class GHPendingFork extends GHPending<GHRepository> {

    /** The new repository can be there before its commits, so this asks for its branch first. */
    private static Answer<GHRepository> ask(GHRepository fork) {
        boolean ready = fork.getDefaultBranch() == null || fork.branch(fork.getDefaultBranch()).endpoint().exists();
        return new Answer<>(ready ? fork.readOptional().orElse(null) : null, Duration.ZERO);
    }

    private final GHRepository fork;

    /**
     * @param fork
     *            what GitHub sent when it accepted the request
     */
    GHPendingFork(GHRepository fork) {
        super(new Answer<>(null, Duration.ZERO), () -> ask(fork));
        this.fork = fork;
    }

    /**
     * Gets the address of the fork, for example to store its name. The repository need not be there yet. Sends no
     * request.
     *
     * @return the reference
     */
    @CheckReturnValue
    public GHRepositoryReference repository() {
        return new GHRepositoryReference(fork.root(), fork.endpoint());
    }
}
