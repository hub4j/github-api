package org.kohsuke.github.v2.internal;

import org.junit.Test;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.GitHubAbuseLimitHandler;
import org.kohsuke.github.v2.GitHubRateLimitHandler;
import org.kohsuke.github.v2.authorization.AuthorizationProvider;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.arrayContaining;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.emptyArray;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;
import static org.kohsuke.github.v2.internal.Script.API;
import static org.kohsuke.github.v2.internal.Script.answer;

/**
 * Tests how requests look, and lists that need more than one.
 */
public class RequesterTest {

    private static GitHubClient client(Script server) {
        return new GitHubClient(API,
                server,
                GitHubRateLimitHandler.FAIL,
                GitHubAbuseLimitHandler.FAIL,
                new GitHubRateLimitChecker(),
                AuthorizationProvider.ANONYMOUS);
    }

    private static String url(String path) {
        Script server = new Script(answer(200, "{}"));
        new Requester(client(server)).withUrlPath(path).with("q", "a b&c").with("n", 1).send();
        return server.requests.get(0).url().toString();
    }

    /** GitHub reports the errors of GraphQL with status 200. */
    @Test
    public void graphQL() {
        new Requester(client(new Script(answer(200, "{\"data\":{}}")))).sendGraphQL();

        Requester failing = new Requester(
                client(new Script(answer(200, "{\"errors\":[{\"message\":\"no such id\"},{\"message\":\"b\"}]}"))));
        assertThat(assertThrows(GHException.class, failing::sendGraphQL).getMessage(),
                is("GraphQL request failed by:[no such id, b]"));
    }

    /** An object that the caller gives to a request reaches the client as it is, and a later header wins. */
    @Test
    public void laterHeaderWins() {
        Script server = new Script(answer(200, "{}"));
        new Requester(client(server)).setHeader("X-Test", "a").setHeader("x-test", "b").send();
        assertThat(server.requests.get(0).allHeaders().get("X-TEST"), is(List.of("b")));
        assertThat(new Requester(client(server)).fetchResponse(Map.class).statusCode(), is(200));
    }

    /** The pages load as the caller reaches them. GitHub says where the next one is. */
    @Test
    public void pages() {
        Script server = new Script(
                answer(200,
                        "[1,2]",
                        "Link",
                        "<" + API + "/a?page=1>; rel=\"prev\", <" + API + "/b?page=2>; rel=\"next\""),
                answer(200, "[3]", "Link", "<" + API + "/a?page=1>; rel=\"prev\""));

        Iterator<Integer[]> pages = new Requester(client(server)).withUrlPath("/a")
                .setHeader("Accept", "text/plain")
                .fetchPages(Integer[].class);

        assertThat(server.requests, hasSize(0));
        assertThat(pages.next(), arrayContaining(1, 2));
        assertThat(server.requests, hasSize(1));
        assertThat(pages.hasNext(), is(true));
        assertThat(pages.next(), arrayContaining(3));
        assertThat(pages.hasNext(), is(false));
        assertThrows(NoSuchElementException.class, pages::next);
        assertThat(server.sent(), contains("GET " + API + "/a", "GET " + API + "/b?page=2"));
        assertThat(server.sent("Accept"), contains("text/plain", "text/plain"));
    }

    /** A list without items still has a page. Only reads have pages. */
    @Test
    public void pagesOfNothing() {
        Requester requester = new Requester(client(new Script(answer(200, "[]"))));
        assertThat(requester.fetchPages(Integer[].class).next(), emptyArray());
        assertThrows(IllegalArgumentException.class, () -> requester.method("POST").fetchPages(Integer[].class));
    }

    /** Arguments go behind the path, or behind the arguments that a path has already. */
    @Test
    public void urls() {
        assertThat(url("/x"), is(API + "/x?q=a+b%26c&n=1"));
        assertThat(url("https://files.example.com"), is("https://files.example.com")); // a full URL is final
        assertThat(assertThrows(GHException.class, () -> url("files")).getMessage(),
                is("Raw URL must start with 'http'"));
        assertThat(assertThrows(GHException.class, () -> url("http:")).getMessage(),
                is("Unable to build GitHub API URL"));
    }
}
