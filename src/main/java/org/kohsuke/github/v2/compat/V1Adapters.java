package org.kohsuke.github.v2.compat;

import org.kohsuke.github.v2.authorization.AuthorizationProvider;
import org.kohsuke.github.v2.connector.GitHubConnector;
import org.kohsuke.github.v2.connector.GitHubConnectorRequest;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.annotation.Nonnull;

/**
 * Lets the 2.x API use parts of a 1.x connection, for applications that have both. The two libraries share no classes,
 * so a 1.x {@code GitHub} itself does not fit.
 *
 * <pre>
 * GitHub github = new GitHubBuilder().withEndpoint(old.getApiUrl())
 *         .withConnector(V1Adapters.connector(connector))
 *         .withAuthorizationProvider(V1Adapters.authorization(credentials))
 *         .build();
 * GHRepository repository = github.repository(oldRepository.getFullName()).read();
 * </pre>
 *
 * This is the only class that needs the 1.x jar, and an application without that jar can use everything else. Each
 * library counts the rate limit by itself, from the answers it gets.
 */
public final class V1Adapters {

    private record Request(
        GitHubConnectorRequest request) implements org.kohsuke.github.connector.GitHubConnectorRequest {

        @Override
        public Map<String, List<String>> allHeaders() {
            return request.allHeaders();
        }

        @Override
        public InputStream body() {
            return request.body();
        }

        @Override
        public String contentType() {
            return request.contentType();
        }

        @Override
        public boolean hasBody() {
            return request.hasBody();
        }

        @Override
        public String header(String name) {
            return request.header(name);
        }

        @Override
        public String method() {
            return request.method();
        }

        @Override
        public URL url() {
            return request.url();
        }
    }

    private static final class Response extends GitHubConnectorResponse {

        private final org.kohsuke.github.connector.GitHubConnectorResponse response;

        Response(GitHubConnectorRequest request, org.kohsuke.github.connector.GitHubConnectorResponse response) {
            super(request, response.statusCode(), response.allHeaders());
            this.response = response;
        }

        @Override
        public void close() throws IOException {
            super.close();
            response.close();
        }

        @Override
        protected InputStream rawBodyStream() throws IOException {
            return response.bodyStream();
        }

        /** The 1.x response unpacked the body already. */
        @Override
        protected InputStream wrapStream(InputStream stream) {
            return stream;
        }
    }

    /**
     * Shares credentials. The 2.x client sends them to its own endpoint, so give both clients the same one.
     * <p>
     * A 1.x provider that sends requests, such as {@code AppInstallationAuthorizationProvider}, works only after a 1.x
     * {@code GitHubBuilder} got it and built its {@code GitHub}.
     *
     * @param provider
     *            the 1.x provider
     * @return the same credentials for {@link org.kohsuke.github.v2.GitHubBuilder#withAuthorizationProvider}
     */
    @Nonnull
    public static AuthorizationProvider authorization(
            @Nonnull org.kohsuke.github.authorization.AuthorizationProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return () -> {
            try {
                return provider.getEncodedAuthorization();
            } catch (org.kohsuke.github.GHException e) {
                throw new IOException(e.getMessage(), e);
            }
        };
    }

    /**
     * Shares an HTTP client with its connections, its proxy and its cache.
     *
     * @param connector
     *            the 1.x connector
     * @return the same connector for {@link org.kohsuke.github.v2.GitHubBuilder#withConnector}
     */
    @Nonnull
    public static GitHubConnector connector(@Nonnull org.kohsuke.github.connector.GitHubConnector connector) {
        Objects.requireNonNull(connector, "connector");
        return request -> new Response(request, connector.send(new Request(request)));
    }

    private V1Adapters() {
    }
}
