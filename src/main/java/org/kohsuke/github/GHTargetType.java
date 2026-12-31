package org.kohsuke.github;

import org.apache.commons.lang3.StringUtils;
import org.kohsuke.github.internal.EnumUtils;

// TODO: Auto-generated Javadoc
/**
 * App installation target type.
 *
 * @author Paulo Miguel Almeida
 * @see GHAppInstallation
 */
public enum GHTargetType {

    /** The enterprise. */
    ENTERPRISE,
    /** The organization. */
    ORGANIZATION,
    /** The user. */
    USER;

    /**
     * Returns GitHub's internal representation of this event.
     *
     * @return the string
     */
    String symbol() {
        return StringUtils.capitalize(EnumUtils.toLowerCaseName(this));
    }
}
