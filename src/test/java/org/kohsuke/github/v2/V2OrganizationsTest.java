package org.kohsuke.github.v2;

import org.junit.Test;
import org.kohsuke.github.GitHubBuilder;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks organizations with their members and teams, and what belongs to the authenticated user.
 */
public class V2OrganizationsTest extends V2TestBase {

    private static final String USER = "'id':3,'login':'octocat','type':'User'";

    private static final String ORGANIZATION = "{'id':2,'login':'o','url':'" + API
            + "/orgs/o','avatar_url':'https://avatars.githubusercontent.com/u/2','description':null}";

    private static final String INVITATION = "{'id':8,'repository':{" + REPO + "},'permissions':'write'}";

    private static String membership(String state) {
        return "{'url':'" + API + "/orgs/o/memberships/octocat','state':'" + state
                + "','role':'member','direct_membership':true,'organization':" + ORGANIZATION + ",'user':{" + USER
                + "},'permissions':{'can_create_repository':false}}";
    }

    /** GitHub writes the API address of a team with ids. */
    private static String team(String slug) {
        return "'id':4,'slug':'" + slug + "','name':'Core Team','permission':'push','privacy':'closed','url':'" + API
                + "/organizations/2/team/4','html_url':'https://github.com/orgs/o/teams/" + slug
                + "','type':'organization','organization_id':2";
    }

    /** What GitHub sends for the default permission is also what the options take. */
    @Test
    public void copyDefaultRepositoryPermission() {
        answers.put("GET /orgs/a", "{'login':'a','default_repository_permission':'read'}");
        answers.put("PATCH /orgs/o", "{'login':'o'}");
        GHPermissionType permission = gitHub.organization("a").read().getDefaultRepositoryPermission();
        assertThat(permission, is(GHPermissionType.READ));
        organization().update(o -> o.defaultRepositoryPermission(permission));
        assertThat(requests, hasItem("PATCH /orgs/o {\"default_repository_permission\":\"read\"}"));
    }

    /** GitHub has no address for one email, so two of them are never the same object. */
    @Test
    public void emails() {
        answers.put("GET /user/emails",
                "[{'email':'octocat@example.com','primary':true,'verified':true,'visibility':'private'},"
                        + "{'email':'other@example.com','primary':false,'verified':false,'visibility':null}]");
        List<GHEmail> emails = gitHub.myself().emails().items().toList();
        assertThat(emails.get(0).getEmail(), is("octocat@example.com"));
        assertThat(emails.get(0).getVisibility(), is("private"));
        assertThat(emails.get(1).isPrimary(), is(false));
        assertThat(emails.get(1).getVisibility(), nullValue());
        assertThat(emails.get(0).equals(gitHub.myself().emails().items().toList().get(0)), is(false));
    }

    /** Anyone can ask who follows a user, and whom the user follows. */
    @Test
    public void followers() {
        answers.put("GET /users/octocat/followers", "[{" + USER + "}]");
        answers.put("GET /users/octocat/following", "[]");
        assertThat(gitHub.user("octocat").followers().items().toList(),
                contains(isAddressEqualTo(gitHub.user("octocat"))));
        assertThat(gitHub.user("octocat").following().items().toList(), empty());
        assertThat(requests, sent("GET /users/octocat/followers", "GET /users/octocat/following"));
    }

    /**
     * The authenticated user lists whom they follow, and changes it. The login is in the address and not in the body.
     */
    @Test
    public void following() {
        answers.put("GET /user/following", "[{" + USER + "}]");
        answers.put("PUT /user/following/octocat", "");
        answers.put("GET /user/following/octocat", "");
        answers.put("DELETE /user/following/octocat", "");
        statuses.put("GET /user/following/refused", 403);
        statuses.put("PUT /user/following/refused", 422);
        statuses.put("DELETE /user/following/refused", 403);
        GHMyFollowing following = gitHub.myself().following();
        assertThat(requests, empty());

        assertThat(following.items().toList(), contains(isAddressEqualTo(gitHub.user("octocat"))));
        following.add("octocat");
        assertThat(following.check("octocat"), is(true));
        assertThat(following.check("missing"), is(false));
        following.remove("octocat");
        assertThat(requests,
                sent("GET /user/following",
                        "PUT /user/following/octocat {}",
                        "GET /user/following/octocat",
                        "GET /user/following/missing",
                        "DELETE /user/following/octocat"));

        assertThat(assertThrows(HttpException.class, () -> following.check("refused")).getStatusCode(), is(403));
        assertThat(assertThrows(HttpException.class, () -> following.add("refused")).getStatusCode(), is(422));
        assertThat(assertThrows(HttpException.class, () -> following.remove("refused")).getStatusCode(), is(403));
        assertThrows(GHNotFoundException.class, () -> following.add("missing"));
    }

    /** The invitation in the list has the verbs of its sender. The receiver answers at another address. */
    @Test
    public void invitationsToRepositories() {
        answers.put("GET /user/repository_invitations", "[" + INVITATION + "]");
        answers.put("PATCH /user/repository_invitations/8", "");
        answers.put("DELETE /user/repository_invitations/9", "");
        GHRepositoryInvitation invitation = gitHub.myself().repositoryInvitations().items().iterator().next();
        assertThat(invitation, isAddressEqualTo(gitHub.repository("o/r").invitation(8)));
        assertThat(invitation, not(equalTo(gitHub.myself().repositoryInvitation(8))));
        gitHub.myself().repositoryInvitation(invitation.getId()).accept();
        gitHub.myself().repositoryInvitation(9).decline();
        assertThat(requests,
                sent("GET /user/repository_invitations",
                        "PATCH /user/repository_invitations/8 {}",
                        "DELETE /user/repository_invitations/9"));
        assertThrows(GHNotFoundException.class, () -> gitHub.myself().repositoryInvitation(9).accept());
    }

    /** An organization lists the same type of issue that an issue has. */
    @Test
    public void issueTypes() {
        answers.put("GET /orgs/o/issue-types",
                "[{'id':1,'node_id':'IT_1','name':'Bug','description':null,'color':'red','is_enabled':true}]");
        GHIssueType type = organization().issueTypes().items().iterator().next();
        assertThat(type.getName(), is("Bug"));
        assertThat(type.getColor(), is(GHIssueTypeColor.RED));
        assertThat(type.isEnabled(), is(true));
    }

    /** Your own keys have an address, and the keys of others have none. */
    @Test
    public void keys() {
        answers.put("GET /users/octocat/keys", "[{'id':5,'key':'ssh-ed25519 AAAA'}]");
        String key = "{'id':5,'key':'ssh-ed25519 AAAA','title':'laptop','verified':true,'read_only':false,"
                + "'created_at':'2026-01-02T03:04:05Z','last_used':null,'url':'" + API + "/user/keys/5'}";
        answers.put("GET /user/keys", "[" + key + "]");
        answers.put("POST /user/keys", key);
        answers.put("DELETE /user/keys/5", "");
        GHUserKey other = gitHub.user("octocat").keys().items().iterator().next();
        assertThat(other.getKey(), is("ssh-ed25519 AAAA"));
        assertThat(other.getCreatedAt(), nullValue());

        GHKey created = gitHub.myself().keys().create("ssh-ed25519 AAAA", k -> k.title("laptop"));
        gitHub.myself().keys().create("ssh-ed25519 AAAA");
        assertThat(created, equalTo(gitHub.myself().keys().items().iterator().next()));
        assertThat(created, isAddressEqualTo(gitHub.myself().key(5)));
        assertThat(created.getCreatedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        created.delete();
        assertThat(requests,
                sent("GET /users/octocat/keys",
                        "POST /user/keys {\"key\":\"ssh-ed25519 AAAA\",\"title\":\"laptop\"}",
                        "POST /user/keys {\"key\":\"ssh-ed25519 AAAA\"}",
                        "GET /user/keys",
                        "DELETE /user/keys/5"));
    }

    /** GitHub lists members at one address and changes their roles at another. */
    @Test
    public void members() {
        answers.put("GET /orgs/o/members?filter=2fa_disabled&role=admin", "[{" + USER + "}]");
        answers.put("GET /orgs/o/outside_collaborators?filter=2fa_insecure", "[]");
        answers.put("PUT /orgs/o/memberships/octocat", membership("pending"));
        answers.put("GET /orgs/o/memberships/octocat", membership("active"));
        answers.put("DELETE /orgs/o/members/octocat", "");
        assertThat(
                organization().members()
                        .query(q -> q.filter(GHMemberQuery.Filter.TWO_FACTOR_DISABLED).role(GHMemberQuery.Role.ADMIN))
                        .toList(),
                contains(isAddressEqualTo(gitHub.user("octocat"))));
        assertThat(
                organization().outsideCollaborators()
                        .query(q -> q.filter(GHOutsideCollaboratorQuery.Filter.TWO_FACTOR_INSECURE))
                        .toList(),
                empty());

        GHMembership invited = organization().members().add("octocat", m -> m.role(GHMemberAddOptions.Role.MEMBER));
        assertThat(invited.getState(), is(GHMembershipState.PENDING));
        assertThat(invited.getRole(), is(GHMembershipRole.MEMBER));
        assertThat(invited.isDirect(), is(true));
        assertThat(invited.canCreateRepository(), is(false));
        assertThat(invited.getEnterpriseTeamSlugs(), nullValue());
        assertThat(invited, isAddressEqualTo(organization().membership("octocat")));
        assertThat(invited.getOrganization(), isAddressEqualTo(organization()));
        assertThat(invited.read().getState(), is(GHMembershipState.ACTIVE));
        assertThat(organization().membership("other").readOptional(), is(Optional.empty()));
        organization().members().remove("octocat");
        assertThat(requests,
                sent("GET /orgs/o/members?filter=2fa_disabled&role=admin",
                        "GET /orgs/o/outside_collaborators?filter=2fa_insecure",
                        "PUT /orgs/o/memberships/octocat {\"role\":\"member\"}",
                        "GET /orgs/o/memberships/octocat",
                        "GET /orgs/o/memberships/other",
                        "DELETE /orgs/o/members/octocat"));
    }

    /** GitHub answers with a status only. Any other error is no answer. */
    @Test
    public void membersExist() {
        answers.put("GET /orgs/o/members/octocat", "");
        answers.put("PUT /orgs/o/public_members/octocat", "");
        answers.put("DELETE /orgs/o/public_members/octocat", "");
        answers.put("GET /orgs/o/public_members", "[{" + USER + "}]");
        statuses.put("GET /orgs/o/members/x", 500);
        assertThat(organization().member("octocat").check(), is(true));
        assertThat(organization().member("other").check(), is(false));
        assertThat(organization().publicMember("octocat").check(), is(false));
        assertThrows(HttpException.class, () -> organization().member("x").check());
        assertThat(organization().publicMembers().items().toList(), hasSize(1));
        requests.clear();
        organization().publicMember("octocat").publicize();
        organization().publicMember("octocat").conceal();
        assertThat(requests, sent("PUT /orgs/o/public_members/octocat {}", "DELETE /orgs/o/public_members/octocat"));
    }

    /** Without the user or the organization, nothing says where a membership is. */
    @Test
    public void membershipsWithoutAddress() {
        answers.put("GET /user/memberships/orgs",
                "[{'state':'active','organization':" + ORGANIZATION + ",'user':null},{'state':'active','user':{" + USER
                        + "}}]");
        for (GHMembership membership : gitHub.myself().memberships().items()) {
            assertThat(assertThrows(GHException.class, membership::read).getMessage(),
                    is("GitHub sent no address for this GHMembership"));
        }
    }

    /** Lists of organizations have summaries, and one read gets the rest. */
    @Test
    public void organizationsOfUsers() {
        answers.put("GET /user/orgs", "[" + ORGANIZATION + "]");
        answers.put("GET /users/octocat/orgs", "[" + ORGANIZATION + "]");
        answers.put("GET /orgs/o", "{'login':'o','name':'The O'}");
        GHOrganizationSummary own = gitHub.myself().organizations().items().iterator().next();
        assertThat(own, equalTo(gitHub.user("octocat").organizations().items().iterator().next()));
        assertThat(own.getDescription(), nullValue());
        assertThat(own.read().getName(), is("The O"));
    }

    /** GitHub sends the address of a membership with the login, also if the caller asked for their own. */
    @Test
    public void ownMemberships() {
        answers.put("GET /user/memberships/orgs?state=pending", "[" + membership("pending") + "]");
        answers.put("PATCH /user/memberships/orgs/o", membership("active"));
        answers.put("GET /user/memberships/orgs/o", membership("active"));
        GHMembership waiting = gitHub.myself()
                .memberships()
                .query(q -> q.state(GHMembershipState.PENDING))
                .iterator()
                .next();
        GHMembership active = gitHub.myself().membership(waiting.getOrganization().getLogin()).accept();
        assertThat(active.getState(), is(GHMembershipState.ACTIVE));
        assertThat(active, not(equalTo(waiting)));
        assertThat(active, isAddressEqualTo(waiting));
        assertThat(active, not(equalTo(gitHub.myself().membership("o"))));
        assertThat(gitHub.myself().membership("o").read(), equalTo(active));
        assertThat(requests,
                sent("GET /user/memberships/orgs?state=pending",
                        "PATCH /user/memberships/orgs/o {\"state\":\"active\"}",
                        "GET /user/memberships/orgs/o"));
    }

    /** The members of a team come with their role. */
    @Test
    public void teamMembers() {
        answers.put("GET /orgs/o/teams/core/members?role=maintainer",
                "[{" + USER + ",'role':'maintainer','inherited':false}]");
        String membership = "{'url':'" + API
                + "/organizations/2/team/4/memberships/octocat','role':'maintainer','state':'active'}";
        answers.put("PUT /orgs/o/teams/core/memberships/octocat", membership);
        answers.put("GET /orgs/o/teams/core/memberships/octocat", membership);
        answers.put("DELETE /orgs/o/teams/core/memberships/octocat", "");
        GHTeamReference core = organization().team("core");
        GHTeamMember member = core.members().query(q -> q.role(GHTeamMemberQuery.Role.MAINTAINER)).iterator().next();
        assertThat(member.getUser(), isAddressEqualTo(gitHub.user("octocat")));
        assertThat(member.getRole(), is(GHTeamRole.MAINTAINER));
        assertThat(member.isInherited(), is(false));
        GHTeamMembership added = core.members().add("octocat", m -> m.role(GHTeamRole.MAINTAINER));
        assertThat(added.getState(), is(GHMembershipState.ACTIVE));
        core.members().add("octocat");
        assertThat(core.membership("octocat").read().getRole(), is(GHTeamRole.MAINTAINER));
        assertThat(core.membership("other").readOptional().isPresent(), is(false));
        core.members().remove("octocat");
        assertThat(requests,
                sent("GET /orgs/o/teams/core/members?role=maintainer",
                        "PUT /orgs/o/teams/core/memberships/octocat {\"role\":\"maintainer\"}",
                        "PUT /orgs/o/teams/core/memberships/octocat {}",
                        "GET /orgs/o/teams/core/memberships/octocat",
                        "GET /orgs/o/teams/core/memberships/other",
                        "DELETE /orgs/o/teams/core/memberships/octocat"));
    }

    /** GitHub does not answer when a team gets a repository, so nothing comes back. */
    @Test
    public void teamRepositories() {
        answers.put("GET /orgs/o/teams/core/repos", "[{" + REPO + "}]");
        answers.put("PUT /orgs/o/teams/core/repos/o/r", "");
        answers.put("DELETE /orgs/o/teams/core/repos/o/r", "");
        GHTeamRepositories repositories = organization().team("core").repositories();
        GHRepositorySummary first = repositories.items().iterator().next();
        assertThat(first, isAddressEqualTo(repository));
        repositories.add(first.getFullName(), r -> r.permission("triage"));
        repositories.add("o/r");
        repositories.remove("o/r");
        assertThat(requests,
                sent("GET /orgs/o/teams/core/repos",
                        "PUT /orgs/o/teams/core/repos/o/r {\"permission\":\"triage\"}",
                        "PUT /orgs/o/teams/core/repos/o/r {}",
                        "DELETE /orgs/o/teams/core/repos/o/r"));
        assertThrows(GHNotFoundException.class, () -> repositories.add("o/other"));
    }

    /** The address of a team has its organization and its slug, whatever GitHub sends as the address. */
    @Test
    public void teams() {
        String full = "{" + team("core") + ",'members_count':2,'parent':{" + team("all") + "},'organization':"
                + ORGANIZATION + "}";
        answers.put("POST /orgs/o/teams", full);
        answers.put("GET /orgs/o/teams/core", full);
        answers.put("PATCH /orgs/o/teams/core", "{" + team("center") + ",'parent':null}");
        answers.put("DELETE /orgs/o/teams/center", "");
        answers.put("GET /orgs/o/teams?team_type=organization", "[{" + team("core") + "}]");
        answers.put("GET /orgs/o/teams/all/teams", "[{" + team("core") + "}]");
        answers.put("GET /user/teams", "[" + full + "]");
        answers.put("GET /repos/o/r/teams", "[{" + team("core") + "}]");
        GHTeam core = organization().teams()
                .create("Core Team",
                        t -> t.privacy(GHTeamPrivacy.CLOSED)
                                .maintainers("octocat")
                                .repositories("o/r")
                                .notificationSetting(GHTeamNotificationSetting.NOTIFICATIONS_DISABLED)
                                .parentTeamId(4_000_000_000L));
        assertThat(core, isAddressEqualTo(organization().team("core")));
        assertThat(core.getPrivacy(), is(GHTeamPrivacy.CLOSED));
        assertThat(core.getMembersCount(), is(2));
        assertThat(core.getOrganization(), isAddressEqualTo(organization()));
        assertThat(core.getEnterpriseId(), nullValue());
        assertThat(core.getParent().childTeams().items().toList(), contains(isAddressEqualTo(core)));
        assertThat(organization().teams().query(q -> q.type(GHTeamQuery.Type.ORGANIZATION)).toList(),
                contains(isAddressEqualTo(core)));
        assertThat(gitHub.myself().teams().items().toList(), contains(isAddressEqualTo(core)));
        assertThat(repository.teams().items().iterator().next().read().getName(), is("Core Team"));
        GHTeam renamed = core.update(t -> t.name("Center").clearParentTeamId());
        assertThat(renamed, not(equalTo(core)));
        assertThat(renamed.getParent(), nullValue());
        renamed.delete();
        assertThat(requests,
                sent("POST /orgs/o/teams {\"name\":\"Core Team\",\"privacy\":\"closed\",\"maintainers\":[\"octocat\"],"
                        + "\"repo_names\":[\"o/r\"],\"notification_setting\":\"notifications_disabled\","
                        + "\"parent_team_id\":4000000000}",
                        "GET /orgs/o/teams/all/teams",
                        "GET /orgs/o/teams?team_type=organization",
                        "GET /user/teams",
                        "GET /repos/o/r/teams",
                        "GET /orgs/o/teams/core",
                        "PATCH /orgs/o/teams/core {\"name\":\"Center\",\"parent_team_id\":null}",
                        "DELETE /orgs/o/teams/center"));
    }

    /** Teams are objects wherever GitHub sends them. */
    @Test
    public void teamsInOtherObjects() {
        answers.put("GET /repos/o/r/pulls/5",
                "{'number':5,'url':'" + API + "/repos/o/r/pulls/5','requested_teams':[{" + team("core") + "}]}");
        answers.put("GET /repos/o/r/branches/main/protection",
                "{'url':'" + API + "/repos/o/r/branches/main/protection','restrictions':{'teams':[{" + team("core")
                        + "}]}}");
        answers.put("GET /repos/o/r/issues/5/timeline",
                "[{'event':'review_requested','requested_team':{" + team("core") + "}}]");
        GHTeamReference core = organization().team("core");
        assertThat(repository.pullRequest(5).read().getRequestedTeams(), contains(isAddressEqualTo(core)));
        assertThat(repository.branch("main").protection().read().getRestrictions().getTeams(),
                contains(isAddressEqualTo(core)));
        GHTimelineItem request = repository.issue(5).timeline().items().iterator().next();
        assertThat(((GHTimelineReviewRequest) request).getRequestedTeam(), isAddressEqualTo(core));
    }

    /**
     * GitHub Enterprise Server has web pages on its own host. If the page names no organization, the team has data and
     * no verbs.
     *
     * @throws IOException
     *             if the client cannot start
     */
    @Test
    public void teamsWithOtherPages() throws IOException {
        GitHub server = GitHub.of(new GitHubBuilder().withEndpoint("https://ghe.example.com/api/v3").build());
        GHTeamSummary team = server.parse(
                "{\"slug\":\"core\",\"html_url\":\"https://ghe.example.com/orgs/o/teams/core\"}",
                GHTeamSummary.class);
        assertThat(team, isAddressEqualTo(server.organization("o").team("core")));
        assertThat(team, not(equalTo(organization().team("core"))));
        for (String json : List.of("{\"slug\":\"core\"}",
                "{\"html_url\":\"https://github.com/orgs/o/teams/core\"}",
                "{\"slug\":\"core\",\"html_url\":\"https://github.com/enterprises/e/teams/core\"}")) {
            GHTeamSummary other = server.parse(json, GHTeamSummary.class);
            assertThat(assertThrows(GHException.class, other::read).getMessage(),
                    is("GitHub sent no address for this GHTeamSummary"));
        }
    }

    /** One request changes several settings, and leaves out what the caller did not set. */
    @Test
    public void updateOrganization() {
        answers.put("PATCH /orgs/o", "{'login':'o','has_organization_projects':true}");
        GHOrganization updated = organization()
                .update(o -> o.hasOrganizationProjects(true).defaultRepositoryPermission(GHPermissionType.NONE));
        assertThat(updated.hasOrganizationProjects(), is(true));
        assertThat(updated, isAddressEqualTo(organization()));
        assertThat(requests,
                sent("PATCH /orgs/o {\"has_organization_projects\":true,\"default_repository_permission\":\"none\"}"));
    }

    private GHOrganizationReference organization() {
        return gitHub.organization("o");
    }
}
