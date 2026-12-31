# Organizations, teams and your own account

## Members

```java
GHOrganizationReference org = github.organization("hub4j");
for (GHUserSummary owner : org.members().query(q -> q.role(GHMemberQuery.Role.ADMIN))) {
    System.out.println(owner.getLogin());
}
GHMembership invited = org.members().add("octocat", m -> m.role(GHMemberAddOptions.Role.MEMBER));
boolean member = org.member("octocat").check();
GHMembershipRole role = org.membership("octocat").read().getRole();
org.members().remove("octocat");
```

- `add` invites a user, and also changes the role of a member. Without a role, an owner becomes a plain member.
- `check()` returns false only if GitHub finds nothing. Any other error throws. 1.x answered `false` for those too.
- `org.publicMember("octocat")` has `check()`, and `publicize()` and `conceal()` for yourself.
- `org.membership("octocat").readOptional()` is empty for a stranger. For an invitation, `getState()` is `PENDING`.

## Teams

```java
GHOrganizationReference org = github.organization("hub4j");
GHTeam team = org.teams().create("Core Team", t -> t.privacy(GHTeamPrivacy.CLOSED).maintainers("octocat"));
team.members().add("hubot", m -> m.role(GHTeamRole.MAINTAINER));
team.repositories().add("hub4j/github-api", r -> r.permission("push"));
for (GHTeamMember member : team.members().items()) {
    System.out.println(member.getUser().getLogin() + " " + member.getRole());
}
boolean belongs = org.team("core-team").membership("octocat").readOptional().isPresent();
team = team.update(t -> t.name("Center"));
```

- The address of a team has the slug, which GitHub makes from the name: `Core Team` gives `core-team`. 1.x used ids. After a rename, use the
  team that `update` returns, because the old object leads nowhere.
- To find a team by the name that people see, look through `org.teams().items()`.
- `repo.teams()`, `team.childTeams()` and `org.teams()` give a `GHTeamSummary`. `read()` adds the parent, the counts and the times.
- A pull request, a branch protection and a request for a review also have teams with these verbs.

## Your own account

```java
GHMyselfReference me = github.myself();
for (GHMembership waiting : me.memberships().query(q -> q.state(GHMembershipState.PENDING))) {
    me.membership(waiting.getOrganization().getLogin()).accept();
}
for (GHRepositoryInvitation invitation : me.repositoryInvitations().items()) {
    me.repositoryInvitation(invitation.getId()).accept();
}
github.myself().following().add("octocat");
GHKey key = me.keys().create("ssh-ed25519 AAAA", k -> k.title("laptop"));
key.delete();
```

The invitations in the list have the verbs of the sender, `update` and `delete`. To answer one, go through `me.repositoryInvitation(id)`.

## From 1.x

| 1.x | 2.x |
|---|---|
| `org.listMembersWithFilter("2fa_disabled")` | `org.members().query(q -> q.filter(GHMemberQuery.Filter.TWO_FACTOR_DISABLED))` |
| `org.hasMember(user)`, `user.isMemberOf(org)` | `org.member(login).check()` |
| `org.add(user, role)`, `org.remove(user)` | `org.members().add(login, m -> m.role(role))`, `org.members().remove(login)` |
| `org.enableOrganizationProjects(true)` | `org.update(o -> o.hasOrganizationProjects(true))` |
| `org.listSecurityManagers()` | none: GitHub removes this list, and has roles of an organization in its place |
| `org.getTeamBySlug("x")` | `org.team("x").read()` |
| `org.getTeams()` | `org.teams().items()` |
| `org.createTeam("x")...create()` | `org.teams().create("x", t -> ...)` |
| `team.hasMember(user)` | `team.membership(login).readOptional()` |
| `team.add(user, role)`, `team.add(repo, permission)` | `team.members().add(login, m -> ...)`, `team.repositories().add(fullName, r -> ...)` |
| `github.getMyTeams()`, `github.getMyOrganizations()` | `github.myself().teams()`, `github.myself().organizations()` |
| `github.getMyInvitations()` | `github.myself().repositoryInvitations()` |
| `membership.activate()` | `github.myself().membership("o").accept()` |
| `user.follow()`, `user.unfollow()` | `github.myself().following().add(login)`, `remove(login)`. New: `check(login)` and `items()` |
| `user.listFollows()` | `user.following()` |
| `user.getKeys()`, `myself.getPublicKeys()` | `user.keys()`, `github.myself().keys()` |
| `myself.getEmails2()` | `github.myself().emails()` |
| `github.listUsers()`, `listOrganizations()` | `github.users().items()`, `github.organizations().items()` |
| `github.listAllPublicRepositories(since)` | `github.repositories().query(q -> q.since(id))`, or `items()` from the first one |
| `user.getLdapDn()` | `user.getLdapDn()` on a `GHUser` from `read()`. It is null on github.com, not an empty `Optional` |

- `org.getTeam(id)` has no counterpart, because GitHub closes down the requests with an id. Look for the id in `org.teams().items()`, and store
  the slug from then on.
- `user.getSuspendedAt()` has no counterpart, because GitHub does not describe that field for a single user. Use the 1.x API for it. The two
  can share one connection: `connection.getUser("octocat").getSuspendedAt()`, with the `connection` that you gave to `GitHub.of`.
