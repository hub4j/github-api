package org.kohsuke.github;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;

/**
 * Updates a team.
 *
 * @see <a href=https://developer.github.com/v3/teams/#update-team>Update team docs</a>
 * @author Rory Kelly
 */
public class GHTeamUpdateBuilder extends GitHubInteractiveObject {

    private final Requester builder;
    private final String urlPath;

    /**
     * Instantiates a new GH team update builder.
     *
     * @param root
     *            the root
     * @param urlPath
     *            the API path of the team to update
     */
    GHTeamUpdateBuilder(GitHub root, String urlPath) {
        super(root);
        this.urlPath = urlPath;
        this.builder = root.createRequest();
    }

    /**
     * Description for this team.
     *
     * @param description
     *            description of team
     * @return a builder to continue with building
     */
    public GHTeamUpdateBuilder description(String description) {
        this.builder.with("description", description);
        return this;
    }

    /**
     * Name for this team.
     *
     * @param name
     *            name of team
     * @return a builder to continue with building
     */
    public GHTeamUpdateBuilder name(String name) {
        this.builder.with("name", name);
        return this;
    }

    /**
     * The notification setting explicitly set for this team.
     *
     * @param notificationSetting
     *            notification setting to be applied
     * @return a builder to continue with building
     */
    public GHTeamUpdateBuilder notifications(GHTeam.NotificationSetting notificationSetting) {
        // GitHub uses underscores in these values. Passing the enum itself would send hyphens.
        this.builder.with("notification_setting",
                Optional.ofNullable(notificationSetting)
                        .map(setting -> setting.name().toLowerCase(Locale.ENGLISH))
                        .orElse(null));
        return this;
    }

    /**
     * Parent team id for this team.
     *
     * @param parentTeamId
     *            parentTeamId of team, or null if you are removing the parent
     * @return a builder to continue with building
     */
    public GHTeamUpdateBuilder parentTeamId(Long parentTeamId) {
        // GitHub removes the parent only when the request contains an explicit null.
        this.builder.withNullable("parent_team_id", parentTeamId);
        return this;
    }

    /**
     * The permission that new repositories will be added to the team with when none is specified.
     *
     * @param permission
     *            permission to be applied
     * @return a builder to continue with building
     * @deprecated see <a href=https://developer.github.com/v3/teams/#update-team>Update team docs</a>
     */
    @Deprecated
    public GHTeamUpdateBuilder permission(GHOrganization.Permission permission) {
        this.builder.with("permission", permission);
        return this;
    }

    /**
     * Privacy for this team.
     *
     * @param privacy
     *            privacy of team
     * @return a builder to continue with building
     */
    public GHTeamUpdateBuilder privacy(GHTeam.Privacy privacy) {
        this.builder.with("privacy", privacy);
        return this;
    }

    /**
     * Updates a team with all the provided parameters.
     *
     * @return the gh team
     * @throws IOException
     *             if team cannot be updated
     */
    public GHTeam update() throws IOException {
        return builder.method("PATCH").withUrlPath(urlPath).fetch(GHTeam.class).wrapUp(root());
    }
}
