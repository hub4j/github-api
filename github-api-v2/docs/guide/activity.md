# Events, notifications, stars and gists

## Events

| 1.x | 2.x |
|---|---|
| `gitHub.getEvents()` | `github.events().items()` |
| `gitHub.getUserPublicEvents(login)` | `github.user(login).publicEvents().items()` |
| `user.listEvents()` | `user.events().items()` |
| `repo.listEvents()`, `org.listEvents()` | `repo.events().items()`, `org.events().items()` |
| `event.getPayload(type)` | `event.parsePayload(type)`, or `event.getPayloadJson()` for the text |
| `event.getType() == GHEvent.PUSH` | `event.getType().equals("PushEvent")` |

GitHub writes the type as text and does not list the values, so the library returns the text.

```java
for (GHEventInfo event : repo.events().items()) {
    if ("PullRequestReviewCommentEvent".equals(event.getType())) {
        var payload = event.parsePayload(GHPullRequestReviewCommentEventPayload.class);
        System.out.println(event.getActor().getLogin() + " " + payload.getComment().getBody());
    }
}
```

The payload has no repository, organization or sender. The event has them: `event.repository()`, `getOrganization()` and `getActor()`.
If the library has no type for a payload, pass your own class or record.

## Notifications

`gitHub.listNotifications()` was an iterator that never ended: it waited and asked again. In 2.x a list ends, and `poll` waits for
new ones.

```java
Instant start = Instant.now();
for (GHNotification notification : github.notifications().query(q -> q.participating(true))) {
    System.out.println(notification.getReason() + " " + notification.getTitle());
    notification.pullRequest().ifPresent(pull -> System.out.println(pull.read().getState()));
}
github.notifications().markAsRead(o -> o.lastReadAt(start));    // leaves newer ones unread
```

To react to new notifications, wait for the next ones. GitHub wants a pause of a minute between two requests, and `await` respects it:

```java
Instant start = Instant.now();
GHNotificationUpdates updates = github.notifications().poll(q -> q.since(start)).await();
while (true) {
    updates.getNotifications().forEach(notification -> System.out.println(notification.getTitle()));
    updates = updates.next().await();
}
```

- For notifications, `await()` has no time limit. It ends when something new arrives, when a request fails, or when someone interrupts the
  thread. If you set a limit, use more than a minute: `updates.next().await(Duration.ofHours(1))`.
- [Waiting for GitHub](../user-guide.md#waiting-for-github) describes `GHPending`.
- `repo.notifications()` has only those of one repository.
- `GHThread` is now `GHNotification`. `read(true)` is now `all(true)`. `notification.isRead()` is `!notification.isUnread()`.
- `getBoundIssue()` read the issue. `notification.issue()` sends nothing and gives a reference, or empty if the notification is about
  something else. For a pull request, use `notification.pullRequest()`.
- `markAsRead()` on the stream did nothing in 1.x, because it sent the wrong request. Now it works.

## Subscriptions, stars and watchers

| 1.x | 2.x |
|---|---|
| `repo.subscribe(true, false)` | `repo.subscription().replace(o -> o.subscribed(true))` |
| `repo.getSubscription()`, which can be null | `repo.subscription().readOptional()` |
| `thread.subscribe(true, true)` | `thread.subscription().replace(o -> o.ignored(true))` |
| `repo.star()`, `repo.unstar()` | `repo.starred().add()`, `repo.starred().remove()` |
| `gist.star()`, `gist.unstar()`, `gist.isStarred()` | `gist.starred().add()`, `gist.starred().remove()`, `gist.starred().check()` |
| `repo.listStargazers2()` | `repo.stargazers().items()`, with the time of each star |
| `repo.listStargazers()` | the same list: take `getUser()` |
| `repo.listSubscribers()` | `repo.subscribers().items()` |
| `user.listStarredRepositories()` | `user.starredRepositories().items()` |
| `user.listSubscriptions()` | none: GitHub retires the list, and sends an empty answer for every user |

Only administrators and collaborators of a repository can read `stargazers()` and `subscribers()`. For others, GitHub answers with 404, and the
library throws a `GHNotFoundException`. The numbers are there for everyone: `repo.read().getStargazersCount()` and `getSubscribersCount()`.

## Gists

```java
GHGist gist = github.myself().gists().create(Map.of("hello.txt", "Hello"), o -> o.description("A greeting").publicGist(true));
gist.update(o -> o.file("hello.txt", "Hello again").renameFile("hello.txt", "greeting.txt").deleteFile("old.txt"));
gist.starred().add();
boolean starred = gist.starred().check();                          // one request

for (GHGistSummary found : github.user("octocat").gists().items()) {
    found.read().getFiles().forEach((name, file) -> System.out.println(name + ": " + file.getContent()));
}
```

- A list has the names and the sizes of the files, but no content. Call `read()` for that.
- `updateFile(name, newName, content)` is now `file(name, content).renameFile(name, newName)`.
- `gist.forks().create()` returns a `GHGistSummary`, because GitHub leaves out the content there too.

## Searches

The builders with a method for each qualifier are gone. Write the terms as you do on the web page:

```java
for (GHRepositorySummary found : github.search().repositories().query("language:java stars:>100", q -> q.sort(GHRepositorySearchQuery.Sort.STARS))) {
    System.out.println(found.getFullName());
}
for (GHCommitSearchResult found : github.search().commits().query("repo:hub4j/github-api author:octocat")) {
    System.out.println(found.getRepository().getFullName() + " " + found.getCommit().getSha());
}
long people = github.search().users().query("type:user location:berlin").readTotalCount();
```
