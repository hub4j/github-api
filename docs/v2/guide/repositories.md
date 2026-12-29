# Repositories: forks, statistics, traffic, keys and webhooks

| 1.x | 2.x |
|---|---|
| `repository.fork()`, `createFork()` | `repo.forks().create(options)` |
| `repository.listForks(sort)` | `repo.forks().query(q -> q.sort(...))` |
| `github.createRepository(name).fromTemplateRepository(...)` | `template.createFromTemplate(name, options)` |
| `repository.listTopics()`, `setTopics(...)` | `repo.topics().read()`, `repo.topics().replace(...)` |
| `repository.listLanguages()` | `repo.readLanguages()` |
| `repository.listContributors()` | `repo.contributors().items()` |
| `repository.getStatistics()` | `repo.statistics()` |
| `getViewTraffic()`, `getTopReferralPaths()` | `repo.traffic().readViews()`, `readTopPaths()` |
| `createAutolink()`, `addDeployKey(...)` | `repo.autolinks().create(...)`, `repo.deployKeys().create(...)` |
| `isVulnerabilityAlertsEnabled()` | `repo.vulnerabilityAlerts().exists()` |
| `createWebHook(url)`, `createHook(...)` on a repository or an organization | `hooks().create(url, options)` on either |

## Forks

GitHub accepts the request and creates the fork later. 1.x waited for it. `create` in 2.x sends one request and returns nothing, and you
decide how long to wait:

```java
repo.forks().create(f -> f.organization("my-team").name("copy"));

GHRepositoryReference fork = github.repository("my-team/copy");
Optional<GHRepository> found = fork.readOptional();
for (int i = 0; i < 10 && found.isEmpty(); i++) {
    Thread.sleep(3000);
    found = fork.readOptional();
}
```

If the fork exists already, GitHub creates none. Without `name`, GitHub takes another name if the owner has a repository with the same one.

## Statistics

GitHub computes the statistics when someone asks. Until they are ready, each method returns an empty `Optional`. It does not wait, and the
next call asks again:

```java
Optional<List<GHCodeFrequency>> weeks = repo.statistics().readCodeFrequency();
if (weeks.isEmpty()) {
    System.out.println("Ask again in some seconds");
}
for (GHCodeFrequency week : weeks.orElse(List.of())) {
    System.out.println(week.getWeek() + " +" + week.getAdditions() + " " + week.getDeletions());
}
```

`getDeletions()` is a negative number here, as GitHub sends it. In `GHContributorWeek` it is a positive one.

## Contributors

GitHub does not find a user for every email address. The list leaves those contributors out unless you ask for them, and they have no user:

```java
for (GHContributor contributor : repo.contributors().query(q -> q.anonymous(true))) {
    GHUserSummary user = contributor.getUser();
    System.out.println(user == null ? contributor.getName() : user.getLogin());
}
```

## Topics

`replace` removes every topic that you leave out. To add one, send the others too:

```java
List<String> topics = new ArrayList<>(repo.topics().read().getNames());
topics.add("java");
repo.topics().replace(topics.toArray(new String[0]));
```

## Webhooks

```java
GHHook hook = github.organization("my-org").hooks()
        .create("https://example.com/hook", h -> h.contentType("json").secret(secret).events("push", "pull_request"));
hook.ping();
```

- `GHHook` is the same type for a repository and for an organization. It has `read`, `delete` and `ping`.
- Without `events`, GitHub sends only `push`. In 1.x, `GHEvent.ALL` meant all of them, and here it is `"*"`.
- Without `contentType`, GitHub sends a form and not JSON.
- `toString()` of the options hides the secret. GitHub sends asterisks in place of it, so `GHHook` has no getter for it.

## Autolinks

GitHub does not say which repository an autolink belongs to. A `GHAutolink` therefore has data and no verbs. Its id leads to the verbs:

```java
for (GHAutolink autolink : repo.autolinks().items()) {
    if ("TICKET-".equals(autolink.getKeyPrefix())) {
        repo.autolink(autolink.getId()).delete();
    }
}
```
