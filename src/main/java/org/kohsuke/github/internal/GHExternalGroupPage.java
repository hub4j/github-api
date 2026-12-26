package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.kohsuke.github.GHExternalGroup;

/**
 * A list of external groups.
 *
 * @author Miguel Esteban Gutiérrez
 */
@SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Internal class, pages are not copied")
public class GHExternalGroupPage implements GitHubPage<GHExternalGroup> {

    private static final GHExternalGroup[] GH_EXTERNAL_GROUPS = new GHExternalGroup[0];

    private GHExternalGroup[] groups;

    /**
     * Creates an empty page.
     */
    public GHExternalGroupPage() {
        this(GH_EXTERNAL_GROUPS);
    }

    /**
     * Creates a page from groups that are already loaded.
     *
     * @param groups
     *            the groups
     */
    public GHExternalGroupPage(GHExternalGroup[] groups) {
        this.groups = groups;
    }

    /**
     * Gets the groups.
     *
     * @return the groups
     */
    public GHExternalGroup[] getGroups() {
        return groups;
    }

    @Override
    public GHExternalGroup[] getItems() {
        return getGroups();
    }
}
