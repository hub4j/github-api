package org.kohsuke.github;

import org.apache.commons.lang3.StringUtils;
import org.kohsuke.github.internal.EnumUtils;

// TODO: Auto-generated Javadoc
/**
 * GitHub Marketplace Account type.
 *
 * @author Paulo Miguel Almeida
 * @see GHMarketplaceAccount
 */
public enum GHMarketplaceAccountType {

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
