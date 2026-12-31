package org.kohsuke.github.v2;

import org.junit.Test;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests events, notifications, subscriptions, stars, gists and three searches as a caller uses them.
 */
public class V2ActivityTest extends V2TestBase {

    /** What a caller writes for a payload that the library has no type for. */
    record Push(
        String ref,
        GHRepositorySummary repository) {
    }

    private static final String EVENT = "{'id':'31502641268','type':'PushEvent','public':true,"
            + "'actor':{'id':5,'login':'octocat','display_login':'octocat','url':'" + API + "/users/octocat'},"
            + "'repo':{'id':1,'name':'o/r','url':'" + API + "/repos/o/r'},'org':{'id':2,'login':'o'},"
            + "'created_at':'2026-01-02T03:04:05Z','payload':PAYLOAD}";

    private static final String GIST = "{'id':'a1b2','public':false,'owner':{'login':'octocat'},'files':{"
            + "'b.txt':{'filename':'b.txt','size':3},'a.txt':{'filename':'a.txt','size':2,CONTENT}}}";

    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");

    private static String thread(String type, String url) {
        return "{'id':'7','reason':'mention','unread':true,'updated_at':'2026-01-02T03:04:05Z','last_read_at':null,"
                + "'repository':{" + REPO + "},'subject':{'title':'It breaks','type':'" + type + "','url':" + url
                + ",'latest_comment_url':null},'url':'" + API + "/notifications/threads/7'}";
    }

    /** One type of collection is at five addresses. */
    @Test
    public void eventLists() {
        answers.put("GET /orgs/o/events", "[" + EVENT.replace("PAYLOAD", "{}") + "]");
        assertThat(gitHub.organization("o").events().items().toList(), hasSize(1));
        for (GHEvents events : List.of(gitHub.events(),
                repository.events(),
                gitHub.user("octocat").events(),
                gitHub.user("octocat").publicEvents())) {
            assertThrows(GHNotFoundException.class, () -> events.readPage(1));
        }
        assertThat(requests,
                sent("GET /orgs/o/events",
                        "GET /events",
                        "GET /repos/o/r/events",
                        "GET /users/octocat/events",
                        "GET /users/octocat/events/public"));
    }

    /** The shape of the payload depends on the type of the event, so the caller chooses. */
    @Test
    public void eventPayload() {
        String comment = "{'action':'created','comment':{'id':3000000000,'body':'Why?'}}";
        answers.put("GET /repos/o/r/events",
                "[" + EVENT.replace("PAYLOAD", "{'ref':'refs/heads/main','size':null}") + ","
                        + EVENT.replace("PAYLOAD", comment) + "," + EVENT.replace(",'payload':PAYLOAD", "") + "]");
        List<GHEventInfo> events = repository.events().items().toList();
        requests.clear();

        GHEventInfo push = events.get(0);
        assertThat(push.getId(), is(31502641268L));
        assertThat(push.getType(), is("PushEvent"));
        assertThat(push.getActor(), isAddressEqualTo(gitHub.user("octocat")));
        assertThat(push.getOrganization(), isAddressEqualTo(gitHub.organization("o")));
        assertThat(push.getRepositoryFullName(), is("o/r"));
        assertThat(push.repository(), isAddressEqualTo(repository));
        assertThat(push.getPayloadJson(), is("{\"ref\":\"refs/heads/main\",\"size\":null}"));
        Push details = push.parsePayload(Push.class);
        assertThat(details.ref(), is("refs/heads/main"));
        assertThat("the event has the repository, and the payload has not", details.repository(), nullValue());

        GHPullRequestReviewCommentPayload created = events.get(1).parsePayload(GHPullRequestReviewCommentPayload.class);
        assertThat(created.getAction(), is(GHPullRequestReviewCommentPayload.Action.CREATED));
        assertThat(created.getComment().getId(), is(3000000000L));
        assertThat(created.getJson(), is(comment.replace('\'', '"')));

        assertThat(events.get(2).getPayloadJson(), nullValue());
        assertThat(events.get(2).parsePayload(Push.class), nullValue());
        assertThat(gitHub.parse("{}", GHEventInfo.class).repository(), nullValue());
        assertThat("an event has no address", events.get(0), not(events.get(1)));
        assertThat(requests, empty());
    }

    /** One value of the request adds, changes, renames and deletes files. */
    @Test
    public void gistChanges() {
        answers.put("PATCH /gists/a1b2", GIST.replace("CONTENT", "'content':'hi','encoding':'utf-8'"));
        GHGistUpdateOptions rename = new GHGistUpdateOptions().renameFile("a.txt", "c.txt");
        GHGist gist = gitHub.gist("a1b2")
                .update(rename.andThen(o -> o.file("a.txt", "new").file("d.txt", "d").deleteFile("b.txt")));
        assertThat(gist.getFiles().get("a.txt").getContent(), is("hi"));
        gitHub.gist("a1b2").update(o -> o.deleteFile("a.txt").file("a.txt", "again").description("x"));
        gitHub.gist("a1b2").update(rename);

        assertThat(requests,
                sent("PATCH /gists/a1b2 {\"files\":{\"a.txt\":{\"filename\":\"c.txt\",\"content\":\"new\"},"
                        + "\"d.txt\":{\"content\":\"d\"},\"b.txt\":null}}",
                        "PATCH /gists/a1b2 {\"files\":{\"a.txt\":{\"content\":\"again\"}},\"description\":\"x\"}",
                        "PATCH /gists/a1b2 {\"files\":{\"a.txt\":{\"filename\":\"c.txt\"}}}"));
        assertThrows(NullPointerException.class, () -> new GHGistUpdateOptions().deleteFile(null));
        assertThrows(NullPointerException.class, () -> new GHGistUpdateOptions().file("a.txt", null));
        assertThrows(NullPointerException.class, () -> new GHGistUpdateOptions().file(null, "a"));
    }

    /** A gist needs a file, so the files are a parameter. */
    @Test
    public void gistCreate() {
        answers.put("POST /gists", GIST.replace("CONTENT", "'content':'hi'"));
        Map<String, String> files = new LinkedHashMap<>();
        files.put("a.txt", "hi");
        files.put("b.txt", "you");
        GHGist gist = gitHub.myself().gists().create(files, o -> o.description("Greetings").publicGist(true));
        gitHub.myself().gists().create(Map.of("a.txt", "hi"));

        assertThat(gist, isAddressEqualTo(gitHub.gist("a1b2")));
        assertThat(gist.isPublic(), is(false));
        assertThat(requests,
                sent("POST /gists {\"description\":\"Greetings\",\"public\":true,"
                        + "\"files\":{\"a.txt\":{\"content\":\"hi\"},\"b.txt\":{\"content\":\"you\"}}}",
                        "POST /gists {\"files\":{\"a.txt\":{\"content\":\"hi\"}}}"));
    }

    /** Lists leave out the content of the files, and the id of a gist is text. */
    @Test
    public void gistLists() {
        String summary = GIST.replace(",CONTENT", "");
        answers.put("GET /users/octocat/gists?since=2026-01-02T03%3A04%3A05Z", "[" + summary + "]");
        answers.put("GET /gists/a1b2",
                GIST.replace("CONTENT", "'content':'hi'").replace("{'id'", "{'fork_of':{'id':'ff'},'id'"));
        answers.put("GET /gists/a1b2/forks", "[" + summary.replace("a1b2", "c3") + ",{'id':'d4'}]");
        GHGistSummary found = gitHub.user("octocat").gists().query(q -> q.since(TIME)).iterator().next();
        assertThat("in the order of GitHub", found.getFiles().keySet(), contains("b.txt", "a.txt"));
        assertThat(found.getFiles().get("a.txt").getSize(), is(2L));
        assertThat(found.getFiles().get("a.txt").getContent(), nullValue());

        GHGist full = found.read();
        assertThat(full, isAddressEqualTo(found));
        assertThat(full.getFiles().get("a.txt").getContent(), is("hi"));
        assertThat(full.getForkOf(), isAddressEqualTo(gitHub.gist("ff")));
        List<GHGistSummary> forks = full.forks().items().toList();
        assertThat(forks.get(0), isAddressEqualTo(gitHub.gist("c3")));
        assertThat(forks.get(1).getFiles(), nullValue());
    }

    /** GitHub answers the question for a star with a status. */
    @Test
    public void gistStarAndFork() {
        GHGistReference gist = gitHub.gist("a1b2");
        assertThat(gist.starred().check(), is(false));
        answers.put("PUT /gists/a1b2/star", "");
        answers.put("GET /gists/a1b2/star", "");
        answers.put("DELETE /gists/a1b2/star", "");
        answers.put("POST /gists/a1b2/forks", "{'id':'ff'}");
        gist.starred().add();
        assertThat(gist.starred().check(), is(true));
        gist.starred().remove();
        assertThat(gist.forks().create(), isAddressEqualTo(gitHub.gist("ff")));
        assertThat(requests,
                contains("GET /gists/a1b2/star",
                        "PUT /gists/a1b2/star {}",
                        "GET /gists/a1b2/star",
                        "DELETE /gists/a1b2/star",
                        "POST /gists/a1b2/forks {}"));
    }

    /** 1.x sent GET here and marked nothing. */
    @Test
    public void markNotificationsAsRead() {
        // GitHub answers 205 with nothing, or 202 if it does the work later
        answers.put("PUT /notifications", "{'message':'later'}");
        statuses.put("PUT /repos/o/r/notifications", 205);
        statuses.put("PATCH /notifications/threads/7", 205);
        gitHub.notifications().markAsRead();
        repository.notifications().markAsRead(o -> o.lastReadAt(TIME));
        gitHub.notification(7).markAsRead();
        assertThat(requests,
                sent("PUT /notifications {}",
                        "PUT /repos/o/r/notifications {\"last_read_at\":\"2026-01-02T03:04:05Z\"}",
                        "PATCH /notifications/threads/7 {}"));
        assertThrows(GHNotFoundException.class, () -> gitHub.notification(8).markAsRead());
    }

    /** The filters are the same for all notifications and for those of one repository. */
    @Test
    public void notifications() {
        String filter = "?all=true&since=2026-01-02T03%3A04%3A05Z";
        answers.put("GET /notifications" + filter, "[" + thread("Release", "null") + "]");
        answers.put("GET /repos/o/r/notifications" + filter, "[]");
        GHNotificationQuery query = new GHNotificationQuery().all(true).since(TIME);
        List<GHNotification> threads = gitHub.notifications().query(query).toList();
        assertThat(repository.notifications().query(query).toList(), empty());

        GHNotification thread = threads.get(0);
        assertThat(thread, isAddressEqualTo(gitHub.notification(7)));
        assertThat(thread.getId(), is(7L));
        assertThat(thread.isUnread(), is(true));
        assertThat(thread.getUpdatedAt(), is(TIME));
        assertThat(thread.getLastReadAt(), nullValue());
        assertThat(thread.getRepository(), isAddressEqualTo(repository));
        assertThat(thread.getTitle(), is("It breaks"));
    }

    /** What a notification is about can be many things. The common ones have a reference. */
    @Test
    public void notificationSubject() {
        GHNotification issue = readThread("Issue", "'" + API + "/repos/o/r/issues/5'");
        assertThat(issue.issue().orElseThrow(), isAddressEqualTo(repository.issue(5)));
        assertThat(issue.getSubjectUrl(), is(URI.create(API + "/repos/o/r/issues/5")));
        assertThat(issue.pullRequest(), is(Optional.empty()));
        assertThat(issue.commit(), is(Optional.empty()));
        assertThat(readThread("PullRequest", "'" + API + "/repos/o/r/pulls/6'").pullRequest().orElseThrow(),
                isAddressEqualTo(repository.pullRequest(6)));
        assertThat(readThread("Commit", "'" + API + "/repos/o/r/commits/abc'").commit().orElseThrow(),
                isAddressEqualTo(repository.commit("abc")));
        assertThat("GitHub sent no address", readThread("Issue", "null").issue(), is(Optional.empty()));
    }

    /** A second call for one file adds to the first. For an option with plain values, the last call wins. */
    @Test
    public void optionsWithKeys() {
        GHGistUpdateOptions both = new GHGistUpdateOptions().file("a.txt", "x").renameFile("a.txt", "b.txt");
        assertThat(both.toString(), containsString("{a.txt={content=x, filename=b.txt}}"));
        GHWorkflowDispatchOptions last = new GHWorkflowDispatchOptions().input("color", "red").input("color", "blue");
        assertThat(last, is(new GHWorkflowDispatchOptions().input("color", "blue")));
    }

    /**
     * The three searches find the types that other lists have. A commit does not say where it is, so its result does.
     */
    @Test
    public void searches() {
        String found = "{'total_count':1,'incomplete_results':false,'items':[ITEM]}";
        answers.put("GET /search/commits?sort=author-date&order=asc&q=fix",
                found.replace("ITEM",
                        "{'sha':'abc','url':'" + API + "/repos/o/r/commits/abc','commit':{'message':'Fix it'},"
                                + "'repository':{" + REPO + "}}"));
        answers.put("GET /search/repositories?sort=help-wanted-issues&q=x", found.replace("ITEM", "{" + REPO + "}"));
        answers.put("GET /search/users?q=x&per_page=1", found.replace("ITEM", BOT));

        GHCommitSearchResult commit = gitHub.search()
                .commits()
                .query("fix", q -> q.sort(GHCommitSearchQuery.Sort.AUTHOR_DATE).direction(GHDirection.ASC))
                .iterator()
                .next();
        assertThat(commit.getCommit(), isAddressEqualTo(repository.commit("abc")));
        assertThat(commit.getCommit().getMessage(), is("Fix it"));
        assertThat(commit.getRepository(), isAddressEqualTo(repository));
        assertThat(
                gitHub.search()
                        .repositories()
                        .query("x", q -> q.sort(GHRepositorySearchQuery.Sort.HELP_WANTED_ISSUES))
                        .toList(),
                contains(isAddressEqualTo(repository)));
        assertThat(gitHub.search().users().query("x").readTotalCount(), is(1L));
    }

    /** GitHub sends the time of a star only with a media type, which every page and the total need. */
    @Test
    public void stargazers() {
        String page = "[{'starred_at':'2026-01-02T03:04:05Z','user':{'login':'octocat'}}]";
        answers.put("GET /repos/o/r/stargazers", page);
        answers.put("next of GET /repos/o/r/stargazers", "/repos/o/r/stargazers?page=2");
        answers.put("GET /repos/o/r/stargazers?page=2", page.replace("{'login':'octocat'}", "null"));
        answers.put("GET /repos/o/r/stargazers?per_page=1", page);
        answers.put("last of GET /repos/o/r/stargazers?per_page=1", "/repos/o/r/stargazers?per_page=1&page=2");
        accepts.clear();
        List<GHStargazer> stargazers = repository.stargazers().items().toList();
        assertThat(stargazers.get(0).getStarredAt(), is(TIME));
        assertThat(stargazers.get(0).getUser(), isAddressEqualTo(gitHub.user("octocat")));
        assertThat(stargazers.get(1).getUser(), nullValue());
        assertThat(repository.stargazers().query(q -> q.pageSize(1)).readTotalCount(), is(2L));
        assertThat(accepts, hasSize(3));
        assertThat(accepts, everyItem(is("application/vnd.github.star+json")));
    }

    /** 1.x sent POST to read the subscription of a thread. */
    @Test
    public void threadSubscription() {
        GHNotificationSubscriptionReference reference = gitHub.notification(7).subscription();
        assertThat(reference.readOptional(), is(Optional.empty()));
        String answer = "{'subscribed':true,'ignored':true,'reason':null,'created_at':null,'url':'" + API
                + "/notifications/threads/7/subscription'}";
        answers.put("GET /notifications/threads/7/subscription", answer);
        answers.put("PUT /notifications/threads/7/subscription", answer);
        answers.put("DELETE /notifications/threads/7/subscription", "");
        assertThat(reference.read(), isAddressEqualTo(reference));
        GHNotificationSubscription blocked = reference.replace(o -> o.ignored(true));
        assertThat(blocked.isIgnored(), is(true));
        blocked.delete();
        assertThat(requests,
                contains("GET /notifications/threads/7/subscription",
                        "GET /notifications/threads/7/subscription",
                        "PUT /notifications/threads/7/subscription {\"ignored\":true}",
                        "DELETE /notifications/threads/7/subscription"));
        GHNotificationSubscription stored = gitHub.parse("{}", GHNotificationSubscription.class);
        assertThrows(GHException.class, stored::delete);
    }

    /** Who watches a repository, and who starred it. */
    @Test
    public void watchingAndStars() {
        String subscription = "{'subscribed':true,'ignored':false,'url':'" + API + "/repos/o/r/subscription'}";
        answers.put("PUT /repos/o/r/subscription", subscription);
        answers.put("DELETE /repos/o/r/subscription", "");
        answers.put("PUT /user/starred/o/r", "");
        answers.put("DELETE /user/starred/o/r", "");
        answers.put("GET /users/octocat/starred?sort=updated", "[{" + REPO + "}]");
        answers.put("GET /users/octocat/subscriptions", ""); // GitHub answers 204 if there are none
        GHRepositorySubscription watching = repository.subscription().replace(o -> o.subscribed(true));
        assertThat(watching, isAddressEqualTo(repository.subscription()));
        watching.delete();
        repository.starred().add();
        assertThat(repository.starred().check(), is(false));
        repository.starred().remove();
        assertThat(
                gitHub.user("octocat")
                        .starredRepositories()
                        .query(q -> q.sort(GHStarredRepositoryQuery.Sort.UPDATED))
                        .toList(),
                contains(isAddressEqualTo(repository)));
        assertThat(gitHub.user("octocat").watchedRepositories().items().toList(), empty());
        assertThat(requests,
                contains("PUT /repos/o/r/subscription {\"subscribed\":true}",
                        "DELETE /repos/o/r/subscription",
                        "PUT /user/starred/o/r {}",
                        "GET /user/starred/o/r",
                        "DELETE /user/starred/o/r",
                        "GET /users/octocat/starred?sort=updated",
                        "GET /users/octocat/subscriptions"));
    }

    private GHNotification readThread(String type, String url) {
        answers.put("GET /notifications/threads/7", thread(type, url));
        return gitHub.notification(7).read();
    }
}
