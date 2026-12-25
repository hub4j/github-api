package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.kohsuke.github.GHAppInstallation;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of GHAppInstallations.
 */
@SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Internal class, pages are not copied")
public class GHAppInstallationsPage implements GitHubPage<GHAppInstallation> {
    private GHAppInstallation[] installations;
    private int totalCount;

    /**
     * Gets the installations.
     *
     * @return the installations
     */
    public GHAppInstallation[] getInstallations() {
        return installations;
    }

    @Override
    public GHAppInstallation[] getItems() {
        return getInstallations();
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
