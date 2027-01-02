package org.kohsuke.github.v2.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.kohsuke.github.v2.GHException;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

import static java.net.HttpURLConnection.HTTP_NO_CONTENT;

/**
 * An answer of GitHub, after the client read its body.
 *
 * @author Liam Newman
 * @param <T>
 *            the type of the data parsed from the body of a {@link GitHubConnectorResponse}.
 */
public final class GitHubResponse<T> {

    private static final Logger LOGGER = Logger.getLogger(GitHubClient.CONFIGURATION_NAME);

    /**
     * Gets the body of the response as a {@link String}.
     *
     * @param connectorResponse
     *            the response to read
     * @return the body of the response as a {@link String}.
     * @throws IOException
     *             if an I/O Exception occurs.
     */
    @Nonnull
    public static String getBodyAsString(GitHubConnectorResponse connectorResponse) throws IOException {
        try (InputStream stream = connectorResponse.bodyStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @CheckForNull
    static String getBodyAsStringOrNull(GitHubConnectorResponse connectorResponse) {
        try {
            return getBodyAsString(connectorResponse);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Parses a {@link GitHubConnectorResponse} body into a new instance of {@code T}.
     *
     * @param injected
     *            the values to inject into the objects, by the name of their class
     */
    @CheckForNull
    static <T> T parseBody(GitHubConnectorResponse connectorResponse, Class<T> type, Map<String, Object> injected)
            throws IOException {
        if (connectorResponse.statusCode() == HTTP_NO_CONTENT) {
            // no content for array should be empty array, and for object null
            return type.isArray() ? type.cast(Array.newInstance(type.getComponentType(), 0)) : null;
        }
        String data = getBodyAsString(connectorResponse);
        try {
            return GitHubClient.getMappingObjectReader(injected).forType(type).readValue(data);
        } catch (JsonProcessingException e) {
            LOGGER.log(Level.FINE, () -> "Failed to deserialize: " + data);
            throw e;
        }
    }

    @CheckForNull
    private final T body;

    private final Map<String, List<String>> headers;

    private final int statusCode;

    GitHubResponse(GitHubConnectorResponse connectorResponse, @CheckForNull T body) {
        this.statusCode = connectorResponse.statusCode();
        this.headers = connectorResponse.allHeaders();
        this.body = body;
    }

    /**
     * The body of the response parsed as a {@code T}.
     *
     * @return body of the response, or null if the answer has none that says anything
     */
    @CheckForNull
    public T body() {
        return body;
    }

    /**
     * Gets the value of a header field for this response.
     *
     * @param name
     *            the name of the header field.
     * @return the value of the header field, or {@code null} if the header isn't set.
     */
    @CheckForNull
    public String header(String name) {
        List<String> values = headers.get(name);
        return values == null ? null : values.get(0);
    }

    /**
     * Gets the body where nothing works without one. GitHub sends none if it only accepted the request, for example.
     *
     * @return the body
     * @throws GHException
     *             if there is none
     */
    @Nonnull
    public T requireBody() {
        if (body == null) {
            throw new GHException("GitHub answered with status " + statusCode + " and no data");
        }
        return body;
    }

    /**
     * The status code for this response.
     *
     * @return the status code for this response.
     */
    public int statusCode() {
        return statusCode;
    }

    Map<String, List<String>> headers() {
        return headers;
    }
}
