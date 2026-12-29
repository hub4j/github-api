package org.kohsuke.github.v2;

import org.junit.Test;
import org.kohsuke.github.GitHubBuilder;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks the groups of an identity provider and their connections to teams.
 */
public class V2ExternalGroupsTest extends V2TestBase {

    private static final String DEVELOPERS = "{'group_id':5,'group_name':'developers','updated_at':'2023-09-13T16:41:28Z'";

    private static final String GROUP = "GET /orgs/o/external-group/5";

    private static final String GROUPS = "GET /orgs/o/external-groups";

    private static final String TEAM = "/orgs/o/teams/core/external-groups";

    private static String group(String... logins) {
        List<String> members = List.of(logins)
                .stream()
                .map(login -> "{'member_id':3,'member_login':'" + login
                        + "','member_name':'Mona','member_email':'mona@example.com'}")
                .toList();
        return DEVELOPERS + ",'teams':[{'team_id':4,'team_name':'Core Team'}],'members':[" + String.join(",", members)
                + "]}";
    }

    /** A team has one group at most, and the same address reads, sets and removes the connection. */
    @Test
    public void connection() {
        answers.put("GET " + TEAM, "{'groups':[]}");
        answers.put("PATCH " + TEAM, group("mona_acme"));
        answers.put("DELETE " + TEAM, "");
        GHTeamExternalGroups groups = organization().team("core").externalGroups();
        assertThat(groups.items().toList(), empty());
        GHExternalGroup connected = groups.connect(5);
        assertThat(connected.getName(), is("developers"));
        assertThat(connected.getTeams().get(0).getName(), is("Core Team"));
        answers.put("GET " + TEAM, "{'groups':[" + DEVELOPERS + "}]}");
        assertThat(groups.items().iterator().next().getId(), is(connected.getId()));
        groups.disconnect();
        assertThat(requests,
                sent("GET " + TEAM, "PATCH " + TEAM + " {\"group_id\":5}", "GET " + TEAM, "DELETE " + TEAM));
    }

    /** The answer for one group has a page of its members, and the collection has the others too. */
    @Test
    public void group() {
        answers.put(GROUP, group("mona_acme"));
        answers.put("next of " + GROUP, "/orgs/o/external-group/5?page=2");
        answers.put(GROUP + "?page=2", group("hubot_acme"));
        GHExternalGroupReference reference = organization().externalGroup(5);
        GHExternalGroup group = reference.read();
        assertThat(group.getId(), is(5L));
        assertThat(group.getUpdatedAt(), is(Instant.parse("2023-09-13T16:41:28Z")));
        assertThat(group.getTeams().get(0).getId(), is(4L));
        assertThat(group.getMembers(), hasSize(1));
        GHExternalGroupMember mona = group.getMembers().get(0);
        assertThat(mona.getEmail(), is("mona@example.com"));
        assertThat("a member leads to the user", mona, isAddressEqualTo(gitHub.user("mona_acme")));

        List<GHExternalGroupMember> members = reference.members().items().toList();
        assertThat(members.stream().map(GHExternalGroupMember::getLogin).toList(), contains("mona_acme", "hubot_acme"));
        assertThat(organization().externalGroup(6).readOptional().isPresent(), is(false));
    }

    /** GitHub names the next page with a token. The library follows the link, and does not count. */
    @Test
    public void groupsWithTokenAsPage() {
        String filtered = GROUPS + "?display_name=dev";
        answers.put(filtered, "{'groups':[" + DEVELOPERS + "}]}");
        answers.put("next of " + filtered, "/orgs/o/external-groups?display_name=dev&page=dG9rZW4%3D");
        answers.put(GROUPS + "?display_name=dev&page=dG9rZW4%3D",
                "{'groups':[{'group_id':6,'group_name':'devices','updated_at':'2023-09-13T16:41:28Z'}]}");
        PagedQuery<GHExternalGroupSummary> found = organization().externalGroups().query(q -> q.displayName("dev"));
        assertThat(requests, empty());
        assertThat(found.toList().stream().map(GHExternalGroupSummary::getName).toList(),
                contains("developers", "devices"));
        assertThat(requests, hasSize(2));
        answers.put(GROUPS, "{'groups':[]}");
        assertThat(organization().externalGroups().items().toList(), empty());
    }

    /**
     * GitHub refuses an organization without Enterprise Managed Users, and a team with members of its own. The
     * exception has the text of GitHub, so the caller can tell the two apart.
     *
     * @throws IOException
     *             never
     */
    @Test
    public void refusals() throws IOException {
        String notManaged = "This organization is not part of externally managed enterprise.";
        String ownMembers = "This team cannot be externally managed since it has explicit members.";
        GHOrganizationReference refusing = GitHub.of(new GitHubBuilder().withConnector(request -> {
            String message = request.url().getPath().contains("/teams/") ? ownMembers : notManaged;
            return new Response(request, 400, "{\"message\":\"" + message + "\"}", Map.of());
        }).build()).organization("o");
        GHTeamExternalGroups connection = refusing.team("core").externalGroups();
        for (HttpException refused : List.of(assertThrows(HttpException.class, () -> connection.connect(5)),
                assertThrows(HttpException.class, () -> connection.items().toList()))) {
            assertThat(refused.getStatusCode(), is(400));
            assertThat(refused.getMessage(), containsString(ownMembers));
        }
        for (HttpException refused : List.of(
                assertThrows(HttpException.class, () -> refusing.externalGroups().items().toList()),
                assertThrows(HttpException.class, () -> refusing.externalGroup(5).readOptional()))) {
            assertThat(refused.getStatusCode(), is(400));
            assertThat(refused.getMessage(), containsString(notManaged));
        }
    }

    private GHOrganizationReference organization() {
        return gitHub.organization("o");
    }
}
