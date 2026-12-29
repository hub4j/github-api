package org.kohsuke.github;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.internal.EnumUtils;
import org.kohsuke.github.internal.GitHubClient;

import java.io.IOException;
import java.net.URL;

// TODO: Auto-generated Javadoc
/**
 * Represents a membership of a user in an organization.
 *
 * @author Kohsuke Kawaguchi
 * @see GHMyself#listOrgMemberships() GHMyself#listOrgMemberships()
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD" }, justification = "JSON API")
public class GHMembership extends GitHubInteractiveObject {

    /**
     * Role of a user in an organization.
     */
    public enum Role {
        /**
         * Organization owner.
         */
        ADMIN,
        /**
         * Non-owner organization member.
         */
        MEMBER;
    }

    /**
     * Whether a role is currently active or waiting for acceptance (pending).
     */
    public enum State {

        /** The active. */
        ACTIVE,
        /** The pending. */
        PENDING;
    }

    /** The organization. */
    GHOrganization organization;

    /** The role. */
    String role;

    /** The state. */
    String state;

    /** The url. */
    String url;

    /** The user. */
    GHUser user;

    /**
     * Create default GHMembership instance
     */
    public GHMembership() {
    }

    /**
     * Accepts a pending invitation to an organization.
     *
     * @throws IOException
     *             the io exception
     * @see GHMyself#getMembership(GHOrganization) GHMyself#getMembership(GHOrganization)
     */
    public void activate() throws IOException {
        root().createRequest().method("PATCH").with("state", State.ACTIVE).withUrlPath(url).fetchInto(this);
    }

    /**
     * Gets organization.
     *
     * @return the organization
     */
    @SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Expected behavior")
    public GHOrganization getOrganization() {
        return organization;
    }

    /**
     * Gets role.
     *
     * @return the role
     */
    public Role getRole() {
        return EnumUtils.parseEnum(Role.class, role);
    }

    /**
     * Gets state.
     *
     * @return the state
     */
    public State getState() {
        return EnumUtils.parseEnum(State.class, state);
    }

    /**
     * Gets url.
     *
     * @return the url
     */
    public URL getUrl() {
        return GitHubClient.parseURL(url);
    }

    /**
     * Gets user.
     *
     * @return the user
     */
    @SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Expected behavior")
    public GHUser getUser() {
        return user;
    }

    /**
     * Wrap.
     *
     * @param root
     *            the root
     * @return the GH membership
     */
    GHMembership wrap(GitHub root) {
        if (user != null)
            user = root.getUser(user);
        return this;
    }
}
