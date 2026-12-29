package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.GHArtifact;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of artifacts result when listing artifacts.
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD", "EI_EXPOSE_REP" }, justification = "JSON API")
public class GHArtifactsPage implements GitHubPage<GHArtifact> {
    private GHArtifact[] artifacts;
    private int totalCount;

    @Override
    public GHArtifact[] getItems() {
        return artifacts;
    }

    /**
     * Gets the total count.
     *
     * @return the total count
     */
    public int getTotalCount() {
        return totalCount;
    }
}
