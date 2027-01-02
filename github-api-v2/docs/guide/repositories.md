# Repositories: forks, statistics, traffic, keys and webhooks

| 1.x | 2.x |
|---|---|
| `repository.fork()`, `createFork()` | `repo.forks().create(options)` |
| `repository.listForks(sort)` | `repo.forks().query(q -> q.sort(...))` |
| `github.createRepository(name).fromTemplateRepository(...)` | `github.myself().repositories().create(name, template, options)` |
| `org.createRepository(name).fromTemplateRepository(...)` | `github.organization("o").repositories().create(name, template, options)` |
| `repository.listTopics()`, `setTopics(...)` | `repo.topics().items()`, `repo.topics().replace(...)` |
| `repository.listLanguages()` | `repo.languages().items()`, each with `getName()` and `getSize()` |
| `repository.listContributors()` | `repo.contributors().items()` |
| `repository.getStatistics()` | `repo.statistics()` |
| `getViewTraffic()`, `getCloneTraffic()` | `repo.traffic().readViews()`, `readClones()` |
| `getTopReferralPaths()`, `getTopReferralSources()` | `repo.traffic().topPaths().items()`, `topReferrers().items()` |
| `createAutolink()`, `addDeployKey(...)` | `repo.autolinks().create(...)`, `repo.deployKeys().create(...)` |
| `isVulnerabilityAlertsEnabled()` | `repo.vulnerabilityAlerts().check()` |
| `createWebHook(url)`, `createHook(...)` on a repository or an organization | `hooks().create(url, options)` on either |

`github.getRepositoryById(id)` is `github.repository(id).read()`. The id survives a new name and a transfer.

When you create a repository, GitHub does not document `has_downloads` on an update, and it does not document `allow_forking` and
`default_branch` on a create. 2.x leaves these out: update the repository after you create it.

1.x returned the languages as a map. To get one from the items, in the order that GitHub sends:

```java
Map<String, Long> sizes = new LinkedHashMap<>();
repo.languages().items().forEach(language -> sizes.put(language.getName(), language.getSize()));
```

`getUrl()` is gone from all types, like the other getters for API addresses. Use the nouns instead. `getHtmlUrl()` is there.

## Templates

A template is the second argument of `create`. The collection says who owns the new repository:

```java
GHRepositoryReference template = github.repository("my-org/service-template");
GHRepository service = github.organization("my-org").repositories()
        .create("billing", template, t -> t.includeAllBranches(true).privateRepository(true));
GHRepository copy = github.myself().repositories().create("try-it", template);
```

GitHub takes only four values here: the name, the description, whether the repository is private, and whether it gets all branches. So these
options have a type of their own, and a license or a home page does not compile. Set the others with `update` afterwards. GitHub can add the
files after it answers.

## Forks

GitHub accepts the request and creates the fork in the background. 1.x always waited for it. In 2.x you decide:

```java
GHPendingFork pending = repo.forks().create(f -> f.organization("my-team").name("copy"));
System.out.println(pending.repository());           // the address is known at once
GHRepository fork = pending.await();                // waits up to a minute for the commits
```

[Waiting for GitHub](../user-guide.md#waiting-for-github) shows the other ways to wait.
If the fork exists already, GitHub creates none. Without `name`, GitHub takes another name if the owner has a repository with the same one.

## Statistics

GitHub computes the statistics when someone asks, so each method returns a [`GHPending`](../user-guide.md#waiting-for-github):

```java
for (GHCodeFrequency week : repo.statistics().readCodeFrequency().await()) {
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
List<String> topics = new ArrayList<>(repo.topics().items().toList());
topics.add("java");
List<String> saved = repo.topics().replace(topics.toArray(new String[0])).getNames();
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

To delete an autolink:

```java
for (GHAutolink autolink : repo.autolinks().items()) {
    if ("TICKET-".equals(autolink.getKeyPrefix())) {
        autolink.delete();
    }
}
```
