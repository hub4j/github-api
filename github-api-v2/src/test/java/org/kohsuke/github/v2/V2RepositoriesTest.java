package org.kohsuke.github.v2;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Checks what surrounds a repository: forks, templates, topics, contributors, statistics, traffic, keys and webhooks.
 */
public class V2RepositoriesTest extends V2TestBase {

    private static final Instant WEEK = Instant.parse("2026-01-04T00:00:00Z");

    private static String hook(String parent) {
        return "{'id':7,'type':'x','name':'web','active':true,'events':['push','*'],'url':'" + API + parent
                + "/hooks/7','config':{'url':'https://example.com/hook?a=[b]','content_type':'json',"
                + "'insecure_ssl':'0','secret':'********'},'created_at':'2026-01-02T03:04:05Z'}";
    }

    /** GitHub does not say which repository an autolink belongs to, so its id leads back to it. */
    @Test
    public void autolinks() {
        String autolink = "{'id':3,'key_prefix':'T-','url_template':'https://example.com/<num>',"
                + "'is_alphanumeric':false,'updated_at':null}";
        answers.put("GET /repos/o/r/autolinks", "[" + autolink + "]");
        answers.put("GET /repos/o/r/autolinks/3", autolink);
        answers.put("POST /repos/o/r/autolinks", autolink);
        answers.put("DELETE /repos/o/r/autolinks/3", "");

        GHAutolink made = repository.autolinks().create("T-", "https://example.com/<num>", a -> a.alphanumeric(false));
        assertThat(made.isAlphanumeric(), is(false));
        assertThat(made.getUpdatedAt(), nullValue());
        GHAutolink found = repository.autolinks().items().toList().get(0);
        assertThat(repository.autolink(found.getId()).read().getUrlTemplate(), is("https://example.com/<num>"));
        repository.autolink(found.getId()).delete();
        assertThat(repository.autolink(4).readOptional(), is(Optional.empty()));
        assertThat(requests,
                sent("POST /repos/o/r/autolinks {\"key_prefix\":\"T-\","
                        + "\"url_template\":\"https://example.com/<num>\",\"is_alphanumeric\":false}",
                        "GET /repos/o/r/autolinks",
                        "GET /repos/o/r/autolinks/3",
                        "DELETE /repos/o/r/autolinks/3",
                        "GET /repos/o/r/autolinks/4"));
    }

    /** An anonymous contributor has a name in place of a user. */
    @Test
    public void contributors() {
        answers.put("GET /repos/o/r/contributors?anon=true",
                "[{'login':'a','id':3,'type':'User','contributions':9},"
                        + "{'type':'Anonymous','name':'B','email':'b@example.com','contributions':1}]");
        List<GHContributor> found = repository.contributors().query(q -> q.anonymous(true)).toList();
        assertThat(found.get(0).getUser(), isAddressEqualTo(gitHub.user("a")));
        assertThat(found.get(0).getName(), nullValue());
        assertThat(found.get(0).getContributionsCount(), is(9));
        assertThat(found.get(1).getUser(), nullValue());
        assertThat(found.get(1).getName(), is("B"));
        assertThat(found.get(1).getEmail(), is("b@example.com"));

        answers.put("GET /repos/o/r/contributors", "");
        assertThat("an empty repository", repository.contributors().items().toList(), empty());
    }

    /** A key knows its address, so the caller can delete what GitHub lists. */
    @Test
    public void deployKeys() {
        String key = "{'id':5,'key':'ssh-ed25519 A','url':'" + API + "/repos/o/r/keys/5','title':'ci',"
                + "'verified':true,'read_only':true,'created_at':'2026-01-02T03:04:05Z','last_used':null}";
        answers.put("POST /repos/o/r/keys", key);
        answers.put("GET /repos/o/r/keys", "[" + key + "]");
        answers.put("DELETE /repos/o/r/keys/5", "");
        GHDeployKey made = repository.deployKeys().create("ssh-ed25519 A", k -> k.title("ci").readOnly(true));
        assertThat(made, isAddressEqualTo(repository.deployKey(5)));
        assertThat(made.getCreatedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(made.getLastUsedAt(), nullValue());
        repository.deployKeys().items().forEach(GHDeployKey::delete);
        assertThat(requests,
                sent("POST /repos/o/r/keys {\"key\":\"ssh-ed25519 A\",\"title\":\"ci\",\"read_only\":true}",
                        "GET /repos/o/r/keys",
                        "DELETE /repos/o/r/keys/5"));
    }

    /** GitHub creates a fork later. The library sends one request and does not wait. */
    @Test
    public void forks() {
        statuses.put("POST /repos/o/r/forks", 202);
        bodies.put("POST /repos/o/r/forks", "{'full_name':'me/r'}");
        assertThat(repository.forks().create().repository(), isAddressEqualTo(gitHub.repository("me/r")));
        repository.forks().create(f -> f.organization("team").name("copy").defaultBranchOnly(true));
        assertThat(gitHub.repository("team/copy").readOptional(), is(Optional.empty()));
        assertThat(requests,
                sent("POST /repos/o/r/forks {}",
                        "POST /repos/o/r/forks {\"organization\":\"team\",\"name\":\"copy\",\"default_branch_only\":true}",
                        "GET /repos/team/copy"));

        answers.put("GET /repos/o/r/forks?sort=stargazers", "[{'full_name':'a/r','fork':true}]");
        assertThat(repository.forks().query(q -> q.sort(GHForkQuery.Sort.STARGAZERS)).toList(),
                contains(isAddressEqualTo(gitHub.repository("a/r"))));

        statuses.put("POST /repos/o/r/forks", 403);
        assertThrows(HttpException.class, () -> repository.forks().create());
    }

    /** GitHub sends one object with the names as keys. The items keep its order, and each loop asks again. */
    @Test
    public void languages() {
        answers.put("GET /repos/o/r/languages", "{'Java':3000000000,'C++':20,'Ada':1}");
        PagedIterable<GHLanguage> languages = repository.languages().items();
        Iterator<GHLanguage> loop = languages.iterator();
        Stream<GHLanguage> stream = languages.stream();
        assertThat("nothing went out before the first item", requests, empty());
        assertThat(loop.next().getSize(), is(3000000000L));
        assertThat(stream.map(GHLanguage::getName).toList(), contains("Java", "C++", "Ada"));
        assertThat(requests, sent("GET /repos/o/r/languages", "GET /repos/o/r/languages"));

        answers.put("GET /repos/o/r/languages", "{}");
        assertThat(languages.toList(), empty());
        answers.remove("GET /repos/o/r/languages");
        assertThrows(GHNotFoundException.class, languages::toList);
    }

    /** GitHub tells how the last delivery went for a webhook of a repository, and not for one of an organization. */
    @Test
    public void lastResponseOfAWebhook() {
        String hook = hook("/repos/o/r");
        answers.put("GET /repos/o/r/hooks/7",
                hook.substring(0, hook.length() - 1)
                        + ",'last_response':{'code':413,'status':null,'message':'Invalid HTTP Response: 413'}}");
        answers.put("GET /orgs/o/hooks/7", hook("/orgs/o"));
        GHHookResponse last = gitHub.repository("o/r").hook(7).read().getLastResponse();
        assertThat(last.getCode(), is(413));
        assertThat(last.getMessage(), is("Invalid HTTP Response: 413"));
        assertThat(last.getStatus(), nullValue());
        assertThat(gitHub.organization("o").hook(7).read().getLastResponse(), nullValue());
    }

    /** Callers log their options, and the secret must not end up there. GitHub still gets it. */
    @Test
    public void secretsStaySecret() {
        answers.put("POST /repos/o/r/hooks", hook("/repos/o/r"));
        GHHookCreateOptions options = new GHHookCreateOptions().contentType("json").secret("hunter2");
        assertThat(options.toString(), is("GHHookCreateOptions{config={content_type=json, secret=(secret)}}"));
        assertThat(options, equalTo(new GHHookCreateOptions().secret("hunter2").contentType("json")));
        assertThat(options, not(new GHHookCreateOptions().secret("hunter3").contentType("json")));
        assertThrows(NullPointerException.class, () -> options.secret(null));

        repository.hooks().create("https://example.com/hook", options);
        assertThat(requests,
                sent("POST /repos/o/r/hooks {\"config\":{\"content_type\":\"json\",\"secret\":\"hunter2\","
                        + "\"url\":\"https://example.com/hook\"},\"name\":\"web\"}"));
        assertThat("the caller's options stay as they were", options.toString(), not(containsString("example.com")));
    }

    /** While GitHub computes the statistics, the caller sees that, and the library sends one request. */
    @Test
    public void statisticsCanBeMissing() {
        GHRepositoryStatistics statistics = repository.statistics();
        List.of("code_frequency", "commit_activity", "contributors", "participation", "punch_card")
                .forEach(name -> statuses.put("GET /repos/o/r/stats/" + name, 202));
        assertThat(statistics.readCodeFrequency().getResult(), is(Optional.empty()));
        assertThat(statistics.readCommitActivity().getResult(), is(Optional.empty()));
        assertThat(statistics.readContributors().getResult(), is(Optional.empty()));
        assertThat(statistics.readParticipation().getResult(), is(Optional.empty()));
        assertThat(statistics.readPunchCard().getResult(), is(Optional.empty()));
        assertThat(requests, hasSize(5));

        answers.put("GET /repos/o/r/stats/punch_card", "");
        assertThat("no commits", statistics.readPunchCard().await(), empty());
        statuses.put("GET /repos/o/r/stats/code_frequency", 422);
        assertThat(assertThrows(HttpException.class, statistics::readCodeFrequency).getStatusCode(), is(422));
        assertThrows(GHNotFoundException.class, () -> gitHub.repository("o/missing").statistics().readParticipation());
    }

    /** GitHub sends some numbers without names, and times as seconds. */
    @Test
    public void statisticsHaveNames() {
        GHRepositoryStatistics statistics = gitHub.repository("o/r").statistics();
        long week = WEEK.getEpochSecond();
        answers.put("GET /repos/o/r/stats/code_frequency", "[[" + week + ",10,-4],[" + (week + 604800) + ",0,0]]");
        answers.put("GET /repos/o/r/stats/punch_card", "[[0,13,5]]");
        answers.put("GET /repos/o/r/stats/commit_activity", "[{'days':[0,1,2,0,0,0,3],'total':6,'week':" + week + "}]");
        answers.put("GET /repos/o/r/stats/contributors",
                "[{'author':" + BOT + ",'total':6,'weeks':[{'w':" + week + ",'a':1,'d':2,'c':3}]},"
                        + "{'author':null,'total':1,'weeks':[]}]");
        answers.put("GET /repos/o/r/stats/participation", "{'all':[3,4],'owner':[1,0]}");

        List<GHCodeFrequency> weeks = statistics.readCodeFrequency().await();
        assertThat(weeks, hasSize(2));
        assertThat(weeks.get(0).getWeek(), is(WEEK));
        assertThat(weeks.get(0).getAdditions(), is(10));
        assertThat(weeks.get(0).getDeletions(), is(-4));

        GHPunchCardItem hour = statistics.readPunchCard().await().get(0);
        assertThat(List.of(hour.getDayOfWeek(), hour.getHourOfDay(), hour.getCommitsCount()), contains(0, 13, 5));

        GHCommitActivity activity = statistics.readCommitActivity().await().get(0);
        assertThat(activity.getWeek(), is(WEEK));
        assertThat(activity.getDays(), contains(0, 1, 2, 0, 0, 0, 3));

        List<GHContributorStats> contributors = statistics.readContributors().await();
        assertThat(contributors.get(0).getAuthor(), isAddressEqualTo(gitHub.user("dependabot[bot]")));
        GHContributorWeek own = contributors.get(0).getWeeks().get(0);
        assertThat(own.getWeek(), is(WEEK));
        assertThat(List.of(own.getAdditions(), own.getDeletions(), own.getCommitsCount()), contains(1, 2, 3));
        assertThat("a deleted account", contributors.get(1).getAuthor(), nullValue());

        GHParticipation participation = statistics.readParticipation().await();
        assertThat(participation.getAllCommitCounts(), contains(3, 4));
        assertThat(participation.getOwnerCommitCounts(), contains(1, 0));
    }

    /** The new repository belongs to the owner of the collection. For an organization, GitHub needs its login. */
    @Test
    public void templates() {
        answers.put("POST /repos/o/r/generate", "{'full_name':'team/new','private':true}");
        GHRepository made = gitHub.organization("team")
                .repositories()
                .create("new", repository, t -> t.privateRepository(true).includeAllBranches(true).description("d"));
        assertThat(made, isAddressEqualTo(gitHub.repository("team/new")));
        gitHub.myself().repositories().create("new", repository, t -> t.includeAllBranches(true));
        gitHub.organization("team").repositories().create("new", repository);
        GHRepositoryReference offline = GitHub.offline().repository("o/r");
        gitHub.myself().repositories().create("new", offline); // sends with the credentials of the collection
        assertThat(requests,
                sent("POST /repos/o/r/generate {\"name\":\"new\",\"owner\":\"team\",\"private\":true,"
                        + "\"include_all_branches\":true,\"description\":\"d\"}",
                        "POST /repos/o/r/generate {\"name\":\"new\",\"include_all_branches\":true}",
                        "POST /repos/o/r/generate {\"name\":\"new\",\"owner\":\"team\"}",
                        "POST /repos/o/r/generate {\"name\":\"new\"}"));
    }

    /** Replacing with nothing removes all. */
    @Test
    public void topics() {
        answers.put("GET /repos/o/r/topics", "{'names':['java','api']}");
        answers.put("PUT /repos/o/r/topics", "{'names':[]}");
        PagedIterable<String> topics = repository.topics().items();
        Stream<String> stream = topics.stream();
        assertThat("nothing went out before the first item", requests, empty());
        assertThat(stream.toList(), contains("java", "api"));
        assertThat(repository.topics().replace("one", "two").getNames(), empty());
        repository.topics().replace();
        assertThat(requests,
                sent("GET /repos/o/r/topics",
                        "PUT /repos/o/r/topics {\"names\":[\"one\",\"two\"]}",
                        "PUT /repos/o/r/topics {\"names\":[]}"));

        answers.put("GET /repos/o/r/topics", "{'names':[]}");
        assertThat(topics.toList(), empty());
        answers.remove("GET /repos/o/r/topics");
        assertThrows(GHNotFoundException.class, topics::toList);
    }

    /** GitHub counts by day unless the caller asks for weeks. */
    @Test
    public void traffic() {
        String counts = "'count':5,'uniques':2,";
        String part = ":[{'timestamp':'2026-01-04T00:00:00Z','count':5,'uniques':2}]}";
        answers.put("GET /repos/o/r/traffic/views", "{" + counts + "'views'" + part);
        answers.put("GET /repos/o/r/traffic/clones?per=week", "{" + counts + "'clones'" + part);
        answers.put("GET /repos/o/r/traffic/popular/paths", "[{'path':'/o/r','title':'o/r','count':3,'uniques':1}]");
        answers.put("GET /repos/o/r/traffic/popular/referrers", "[{'referrer':'Google','count':4,'uniques':3}]");
        GHRepositoryTraffic traffic = repository.traffic();
        assertThat(traffic.readViews().getViews().get(0).getTimestamp(), is(WEEK));
        assertThat(traffic.readClones(c -> c.per(GHTrafficOptions.Per.WEEK)).getClones().get(0).getCount(), is(5));
        requests.clear();
        Stream<GHTrafficPath> paths = traffic.topPaths().items().stream();
        Stream<GHTrafficReferrer> referrers = traffic.topReferrers().items().stream();
        assertThat("nothing went out before the first item", requests, empty());
        assertThat(paths.map(GHTrafficPath::getPath).toList(), contains("/o/r"));
        assertThat(referrers.map(GHTrafficReferrer::getReferrer).toList(), contains("Google"));
        assertThat(requests, sent("GET /repos/o/r/traffic/popular/paths", "GET /repos/o/r/traffic/popular/referrers"));
        statuses.put("GET /repos/o/x/traffic/views", 403);
        assertThrows(HttpException.class, () -> gitHub.repository("o/x").traffic().readViews());
    }

    /** The caller's file can fail. Then the library sends nothing. */
    @Test
    public void uploadOfUnreadableContent() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("disk gone");
            }
        };
        requests.clear();
        GHException e = assertThrows(GHException.class,
                () -> repository.release(1).assets().create("a.txt", "text/plain", broken));
        assertThat(e.getMessage(), is("Failed to read the content to upload: disk gone"));
        assertThat(requests, empty());
    }

    /** GitHub answers with a status only. */
    @Test
    public void vulnerabilityAlerts() {
        assertThat(repository.vulnerabilityAlerts().check(), is(false));
        answers.put("GET /repos/o/r/vulnerability-alerts", "");
        assertThat(repository.vulnerabilityAlerts().check(), is(true));
        statuses.put("GET /repos/o/x/vulnerability-alerts", 500);
        assertThrows(GHException.class, () -> gitHub.repository("o/x").vulnerabilityAlerts().check());
    }

    /** One type serves repositories and organizations, and each webhook knows where it belongs. */
    @Test
    public void webhooks() {
        GHOrganizationReference organization = gitHub.organization("o");
        for (String parent : List.of("/repos/o/r", "/orgs/o")) {
            GHHooks hooks = parent.startsWith("/orgs") ? organization.hooks() : repository.hooks();
            requests.clear();
            answers.put("GET " + parent + "/hooks", "[" + hook(parent) + "]");
            answers.put("GET " + parent + "/hooks/7", hook(parent));
            answers.put("POST " + parent + "/hooks", hook(parent));
            answers.put("POST " + parent + "/hooks/7/pings", "");
            answers.put("DELETE " + parent + "/hooks/7", "");
            hooks.create("https://example.com", h -> h.events("push", "*").active(false).insecureSsl(true)).ping();
            for (GHHook hook : hooks.items()) {
                hook.read().delete();
            }
            assertThat(requests,
                    sent("POST " + parent + "/hooks {\"name\":\"web\",\"events\":[\"push\",\"*\"],\"active\":false,"
                            + "\"config\":{\"insecure_ssl\":\"1\",\"url\":\"https://example.com\"}}",
                            "POST " + parent + "/hooks/7/pings {}",
                            "GET " + parent + "/hooks",
                            "GET " + parent + "/hooks/7",
                            "DELETE " + parent + "/hooks/7"));
        }

        GHHook ours = repository.hook(7).read();
        assertThat(ours, isAddressEqualTo(repository.hook(7)));
        assertThat(ours, not(organization.hook(7).read()));
        assertThat(ours.getEvents(), contains("push", "*"));
        assertThat("the text as someone typed it", ours.getPayloadUrl(), is("https://example.com/hook?a=[b]"));
        assertThat(ours.isInsecureSsl(), is(false));
        assertThat(ours.getContentType(), is("json"));

        answers.put("GET /repos/o/r/hooks/7", "{'id':7}");
        GHHook unknown = repository.hook(7).read();
        assertThat(unknown.isInsecureSsl(), nullValue());
        assertThat("GitHub sent no address", assertThrows(GHException.class, unknown::ping), notNullValue());
    }
}
