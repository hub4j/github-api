package org.kohsuke.github;

import org.junit.Test;
import org.kohsuke.github.internal.GitHubClient;

import java.io.IOException;

import static org.hamcrest.Matchers.equalTo;

// TODO: Auto-generated Javadoc

/**
 * The Class GHTeamUpdateBuilderTest.
 *
 * GHTeam does not expose the parent team or the notification setting. The recorded requests verify those: WireMock only
 * matches an update whose JSON body is exactly the expected one.
 *
 * @author Rory Kelly
 */
public class GHTeamUpdateBuilderTest extends AbstractGitHubWireMockTest {

    private static final String NEW_PARENT_TEAM_SLUG = "dummy-new-parent-team";

    private static final String TEAM_TO_UPDATE_NEW_DESCRIPTION = "Updated by GHTeamUpdateBuilderTest";
    private static final String TEAM_TO_UPDATE_NEW_NAME = "dummy-team-updated";
    private static final GHTeam.NotificationSetting TEAM_TO_UPDATE_NEW_NOTIFICATIONS = GHTeam.NotificationSetting.NOTIFICATIONS_DISABLED;
    @Deprecated
    private static final GHOrganization.Permission TEAM_TO_UPDATE_NEW_PERMISSIONS = GHOrganization.Permission.PUSH;
    private static final GHTeam.Privacy TEAM_TO_UPDATE_NEW_PRIVACY = GHTeam.Privacy.CLOSED;

    private static final String TEAM_TO_UPDATE_SLUG = "dummy-team-to-update";

    /**
     * Create default GHTeamBuilderTest instance
     */
    public GHTeamUpdateBuilderTest() {
    }

    /**
     * Given a team, when updating the team with a different parent team, then the team is updated with the new parent
     * team.
     *
     * @throws IOException
     *             exception thrown if there is an issue with Wiremock
     */
    @Test
    public void testUpdateTeamWithNewParentTeam() throws IOException {
        // Get the org and teams
        GHOrganization org = gitHub.getOrganization(GITHUB_API_TEST_ORG);
        GHTeam teamToUpdate = org.getTeamBySlug(TEAM_TO_UPDATE_SLUG);
        GHTeam newParentTeam = org.getTeamBySlug(NEW_PARENT_TEAM_SLUG);

        // Update team with different parent team
        GHTeam updatedTeam = getCommonBuilder(teamToUpdate).parentTeamId(newParentTeam.getId()).update();

        validateUpdatedTeam(updatedTeam);
    }

    /**
     * Given a team, when updating the team with no change to parent team, then the team is updated with no change to
     * the parent team.
     *
     * @throws IOException
     *             exception thrown if there is an issue with Wiremock
     */
    @Test
    public void testUpdateTeamWithNoChangeToParentTeam() throws IOException {
        // Get the org and team
        GHOrganization org = gitHub.getOrganization(GITHUB_API_TEST_ORG);
        GHTeam teamToUpdate = org.getTeamBySlug(TEAM_TO_UPDATE_SLUG);

        // update team with no change to parent team
        GHTeam updatedTeam = getCommonBuilder(teamToUpdate).update();

        validateUpdatedTeam(updatedTeam);
    }

    /**
     * Teams returned from pull requests have no organization, and a team's name can differ from its slug. Updating such
     * a team uses the team's URL.
     *
     * @throws IOException
     *             exception thrown if there is an issue with Wiremock
     */
    @Test
    public void testUpdateTeamWithoutOrganization() throws IOException {
        String json = "{\"id\":20138402,\"name\":\"My Team\",\"slug\":\"my-team\",\"url\":\"" + gitHub.getApiUrl()
                + "/organizations/7544739/team/20138402\"}";
        GHTeam team = GitHubClient.getMappingObjectReader(gitHub).forType(GHTeam.class).readValue(json);

        GHTeam updatedTeam = team.updateTeam().notifications(GHTeam.NotificationSetting.NOTIFICATIONS_ENABLED).update();

        assertThat(updatedTeam.getId(), equalTo(20138402L));
        assertThat(updatedTeam.getSlug(), equalTo("my-team"));
    }

    /**
     * Given a team, when updating the team with a removed parent team, then the team is updated and has no parent team.
     *
     * @throws IOException
     *             exception thrown if there is an issue with Wiremock
     */
    @Test
    public void testUpdateTeamWithRemovedParentTeam() throws IOException {
        // Get the org and team
        GHOrganization org = gitHub.getOrganization(GITHUB_API_TEST_ORG);
        GHTeam teamToUpdate = org.getTeamBySlug(TEAM_TO_UPDATE_SLUG);

        // Update team with removed parent team
        GHTeam updatedTeam = getCommonBuilder(teamToUpdate).parentTeamId(null).update();

        validateUpdatedTeam(updatedTeam);
    }

    /**
     * Get the GHTeamUpdateBuilder instance with the common fields set for updating a team, to be used in the different
     * update scenarios.
     *
     * @param teamToUpdate
     *            the base team to update
     * @return the GHTeamUpdateBuilder instance with the common fields set for updating a team
     */
    private GHTeamUpdateBuilder getCommonBuilder(GHTeam teamToUpdate) {
        return teamToUpdate.updateTeam()
                .name(TEAM_TO_UPDATE_NEW_NAME)
                .description(TEAM_TO_UPDATE_NEW_DESCRIPTION)
                .privacy(TEAM_TO_UPDATE_NEW_PRIVACY)
                .notifications(TEAM_TO_UPDATE_NEW_NOTIFICATIONS)
                .permission(TEAM_TO_UPDATE_NEW_PERMISSIONS);
    }

    /**
     * Assert that the updated team has the expected updated values.
     *
     * @param updatedTeam
     *            the team to assert the updated values on
     */
    private void validateUpdatedTeam(GHTeam updatedTeam) {
        assertThat(updatedTeam.getName(), equalTo(TEAM_TO_UPDATE_NEW_NAME));
        assertThat(updatedTeam.getDescription(), equalTo(TEAM_TO_UPDATE_NEW_DESCRIPTION));
        assertThat(updatedTeam.getPrivacy(), equalTo(TEAM_TO_UPDATE_NEW_PRIVACY));
        assertThat(updatedTeam.getPermission(), equalTo(TEAM_TO_UPDATE_NEW_PERMISSIONS.name().toLowerCase()));
    }
}
