package org.kohsuke.github;

import org.kohsuke.github.internal.EnumUtils;

// TODO: Auto-generated Javadoc
/**
 * App installation repository selection.
 *
 * @author Paulo Miguel Almeida
 * @see GHAppInstallation
 */
public enum GHRepositorySelection {

    /** The selected. */
    SELECTED,
    /** The all. */
    ALL;

    /**
     * Returns GitHub's internal representation of this event.
     *
     * @return the string
     */
    String symbol() {
        return EnumUtils.toLowerCaseName(this);
    }
}
