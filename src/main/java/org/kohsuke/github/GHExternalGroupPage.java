package org.kohsuke.github;

/**
 * A list of external groups.
 *
 * @author Miguel Esteban Gutiérrez
 */
class GHExternalGroupPage implements GitHubPage<GHExternalGroup> {

    private static final GHExternalGroup[] GH_EXTERNAL_GROUPS = new GHExternalGroup[0];

    private GHExternalGroup[] groups;

    GHExternalGroupPage() {
        this(GH_EXTERNAL_GROUPS);
    }

    GHExternalGroupPage(GHExternalGroup[] groups) {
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
