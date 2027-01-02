package org.kohsuke.github.v2.internal;

import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * A server for tests of the engine. It gives one answer after the other and repeats the last one.
 */
final class Script implements GitHubConnector {

    private static final class Response extends GitHubConnectorResponse {

        private final String body;

        Response(GitHubConnectorRequest request, Answer answer) {
            super(request, answer.status(), answer.headers());
            this.body = answer.body();
        }

        @Override
        protected InputStream rawBodyStream() throws IOException {
            if (body == null) {
                throw new IOException("body lost");
            }
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * @param body
     *            the body, or null for one that is not readable
     */
    record Answer(
        int status,
        String body,
        Map<String, List<String>> headers) {
    }

    static final String API = "https://api.example.com";

    /** Makes an answer. The headers are names and values in turn. */
    static Answer answer(int status, String body, String... headers) {
        Map<String, List<String>> map = new HashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            map.put(headers[i], List.of(headers[i + 1]));
        }
        return new Answer(status, body, map);
    }

    private final Deque<Answer> answers = new ArrayDeque<>();

    final List<GitHubConnectorRequest> requests = new ArrayList<>();

    Script(Answer... answers) {
        this.answers.addAll(List.of(answers));
    }

    @Override
    public GitHubConnectorResponse send(GitHubConnectorRequest request) {
        requests.add(request);
        return new Response(request, answers.size() > 1 ? answers.poll() : answers.peek());
    }

    Stream<String> paths() {
        return requests.stream().map(request -> request.url().getPath());
    }

    /** What the client sent: the method and the URL of each request. */
    List<String> sent() {
        return requests.stream().map(request -> request.method() + " " + request.url()).toList();
    }

    /** The values of one header, with null for each request without it. */
    List<String> sent(String header) {
        return requests.stream().map(request -> request.header(header)).toList();
    }
}
