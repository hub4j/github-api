package org.kohsuke.github.internal;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.kohsuke.github.GHRateLimit;

import java.util.Objects;

import javax.annotation.Nonnull;

// TODO: Auto-generated Javadoc
/**
 * The Class JsonRateLimit.
 *
 * @author Kohsuke Kawaguchi
 */
public final class JsonRateLimit {

    /** The resources. */
    @Nonnull
    private final GHRateLimit resources;

    @JsonCreator
    private JsonRateLimit(@Nonnull @JsonProperty(value = "resources", required = true) GHRateLimit resources) {
        Objects.requireNonNull(resources);
        this.resources = resources;
    }

    /**
     * Gets the resources.
     *
     * @return the rate limit for each resource
     */
    @Nonnull
    public GHRateLimit getResources() {
        return resources;
    }
}
