package org.kohsuke.github.v2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.commons.io.IOUtils;
import org.hamcrest.Description;
import org.hamcrest.Matcher;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Before;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.*;

/**
 * A GitHub that answers from a map, for the tests of the 2.x API. It records what each call sends.
 */
abstract class V2TestBase {

    static final class Response extends GitHubConnectorResponse {
        private final String body;

        Response(GitHubConnectorRequest request, int status, String body, Map<String, List<String>> headers) {
            super(request, status, headers);
            this.body = body;
        }

        @Override
        protected InputStream rawBodyStream() {
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    static final String API = "https://api.github.com";

    static final String BOT = "{'id':49699333,'login':'dependabot[bot]','type':'Bot',"
            + "'avatar_url':'https://avatars.githubusercontent.com/in/29110',"
            + "'html_url':'https://github.com/users/dependabot[bot]'}";

    static final String LABEL = "{'id':7,'url':'" + API
            + "/repos/o/r/labels/kind/bug','name':'kind/bug','color':'ff0000','description':null,'default':false}";

    static final String REPO = "'id':1,'name':'r','full_name':'o/r','private':false,'fork':true,"
            + "'default_branch':'main','url':'" + API + "/repos/o/r','html_url':'https://github.com/o/r',"
            + "'owner':{'id':2,'login':'o','type':'Organization'}";

    /** What GitHub sent to the tests of 1.x, which are in the build above this one. */
    static final Path V1_RECORDED = Path.of("../src/test/resources/org/kohsuke/github");

    /** Matches an object whose address is the address of the expected reference, whatever its content. */
    static Matcher<GHReference> isAddressEqualTo(GHReference expected) {
        return new TypeSafeMatcher<GHReference>() {
            @Override
            public void describeTo(Description description) {
                description.appendText("the same address as ").appendValue(expected);
            }

            @Override
            protected boolean matchesSafely(GHReference item) {
                return item.isAddressEqual(expected);
            }
        };
    }

    static Matcher<Iterable<? extends String>> sent(String... expected) {
        return contains(Stream.of(expected).map(V2TestBase::sortKeys).toArray(String[]::new));
    }

    static Matcher<String> sentOne(String expected) {
        return is(sortKeys(expected));
    }

    /** The order of keys in a request body means nothing. */
    static String sortKeys(String request) {
        int body = request.indexOf(" {");
        if (body < 0) {
            return request;
        }
        try {
            ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            return request.substring(0, body + 1)
                    + mapper.writeValueAsString(mapper.readValue(request.substring(body), TreeMap.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    final Map<String, String> answers = new HashMap<>();

    final Map<String, Integer> statuses = new HashMap<>();

    /** What GitHub sends together with a status from {@link #statuses}, in place of an error. */
    final Map<String, String> bodies = new HashMap<>();

    /** How many seconds GitHub asks to wait before the next request for notifications. */
    final Map<String, String> pollInterval = new HashMap<>();

    /** How long GitHub asks to wait for something that it still makes. */
    final Map<String, String> retryAfter = new HashMap<>();

    final List<String> accepts = new ArrayList<>();

    final Map<String, String> contentTypes = new HashMap<>();

    final List<String> requests = new ArrayList<>();

    /** The requests with the default page size, which {@link #requests} leaves out. */
    final List<String> urls = new ArrayList<>();

    GitHub gitHub;

    GHRepository repository;

    /**
     * Connects to a GitHub that answers from {@link #answers} and with 404 for everything else.
     */
    @Before
    public void connect() {
        gitHub = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            String line = request.method() + " " + request.url().toString().replaceFirst("^" + API, "");
            accepts.add(request.header("Accept"));
            String body = request.hasBody() ? IOUtils.toString(request.body(), StandardCharsets.UTF_8) : "";
            urls.add(line);
            line = line.replaceFirst("[?&]per_page=100$", "");
            requests.add(sortKeys((line + " " + body).trim()));
            String key = line;
            String answer = answers.get(line);
            Map<String, List<String>> headers = new HashMap<>();
            List<String> links = Stream.of("next", "last")
                    .filter(rel -> answers.containsKey(rel + " of " + key))
                    .map(rel -> "<" + API + answers.get(rel + " of " + key) + ">; rel=\"" + rel + "\"")
                    .toList();
            if (!links.isEmpty()) {
                headers.put("Link", List.of(String.join(", ", links)));
            }
            if (contentTypes.containsKey(line)) {
                headers.put("Content-Type", List.of(contentTypes.get(line)));
            }
            if (pollInterval.containsKey(line)) {
                headers.put("X-Poll-Interval", List.of(pollInterval.get(line)));
            }
            if (retryAfter.containsKey(line)) {
                headers.put("Retry-After", List.of(retryAfter.get(line)));
            }
            int status = answer == null ? statuses.getOrDefault(line, 404) : answer.isEmpty() ? 204 : 200;
            return new Response(request,
                    status,
                    (answer == null ? bodies.getOrDefault(line, "{'message':'Not Found'}") : answer).replace('\'', '"'),
                    headers);
        }).build();
        answers.put("GET /repos/o/r", "{" + REPO + ",'subscribers_count':9,'network_count':4,'parent':{" + REPO + "}}");
        repository = gitHub.repository("o/r").read();
        requests.clear();
    }
}
