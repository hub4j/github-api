# External groups

An enterprise with Enterprise Managed Users has groups at its identity provider. If you connect one to a team, the identity provider decides who
is in the team. GitHub Enterprise Cloud is the only product with these operations.

```java
GHOrganizationReference org = github.organization("octo-org");
GHExternalGroupSummary group = org.externalGroups().query(q -> q.displayName("developers")).iterator().next();
for (GHExternalGroupMember member : org.externalGroup(group.getId()).members().items()) {
    System.out.println(member.getLogin() + " " + member.getEmail());
}

GHTeamExternalGroups connection = org.team("core-team").externalGroups();
connection.connect(group.getId());
for (GHExternalGroupSummary connected : connection.items()) {
    System.out.println(connected.getName());
}
connection.disconnect();
```

- `displayName` finds every group whose name contains the text.
- `org.externalGroup(id).read()` gives the group with its teams and the first 30 members. `members()` gives all of them.
- A member is also a reference to the user, so `member.read()` reads the account.
- GitHub links each page of `org.externalGroups()` to the next with a token. Use `items()` or `pages()`, and not `readPage(3)`.

GitHub answers with status 400 if the enterprise does not manage its users, or if the team has members of its own. Each is an `HttpException`, and
`getMessage()` contains the text of GitHub, which says what is wrong:

```java
try {
    github.organization("octo-org").team("core-team").externalGroups().connect(5);
} catch (HttpException e) {
    if (e.getStatusCode() == 400) {
        System.out.println(e.getMessage());
    }
}
```

## From 1.x

| 1.x | 2.x |
|---|---|
| `org.listExternalGroups()` | `org.externalGroups().items()` |
| `org.listExternalGroups("dev")` | `org.externalGroups().query(q -> q.displayName("dev"))` |
| `org.getExternalGroup(5)`, `group.refresh()` | `org.externalGroup(5).read()` |
| `group.getMembers()` | `org.externalGroup(5).members().items()` |
| `team.getExternalGroups()` | `team.externalGroups().items()` |
| `team.connectToExternalGroup(5)` | `team.externalGroups().connect(5)` |
| `team.deleteExternalGroupConnection()` | `team.externalGroups().disconnect()` |
| `GHNotExternallyManagedEnterpriseException`, `GHTeamCannotBeExternallyManagedException` | `HttpException` with status 400 |
