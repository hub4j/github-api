package org.kohsuke.github.v2.connector;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertThrows;

/**
 * Tests how often, and how, a body can be read.
 */
public class GitHubConnectorResponseTest {

    private static final class Response extends GitHubConnectorResponse {

        private final InputStream body;

        Response(int status, InputStream body, Map<String, List<String>> headers) {
            super(null, status, headers);
            this.body = body;
        }

        @Override
        protected InputStream rawBodyStream() {
            return body;
        }
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String text(GitHubConnectorResponse response) throws IOException {
        return new String(response.bodyStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    /**
     * An error from closing a body that the caller has already read must not hide the body.
     *
     * @throws IOException
     *             if the test fails
     */
    @Test
    public void closingFails() throws IOException {
        InputStream body = new ByteArrayInputStream(new byte[]{ 'a' }) {
            @Override
            public void close() throws IOException {
                throw new IOException("connection reset");
            }
        };
        try (Response response = new Response(404, body, Map.of())) {
            assertThat(text(response), is("a"));
            assertThat(text(response), is("a"));
        }
    }

    /**
     * Servers can pack the body.
     *
     * @throws IOException
     *             if the test fails
     */
    @Test
    public void encodings() throws IOException {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(packed)) {
            out.write('a');
        }
        InputStream body = new ByteArrayInputStream(packed.toByteArray());
        assertThat(text(new Response(200, body, Map.of("content-encoding", List.of("gzip")))), is("a"));

        Response unknown = new Response(200, stream("a"), Map.of("Content-Encoding", List.of("br")));
        assertThrows(UnsupportedOperationException.class, unknown::bodyStream);
    }

    /** The case of a header means nothing. */
    @Test
    public void headers() {
        Response response = new Response(200, null, Map.of("X-A", List.of("7", "8"), "X-B", List.of("b")));
        assertThat(response.header("x-a"), is("7"));
        assertThat(response.header("x-c"), nullValue());
        assertThat(response.parseInt("x-a"), is(7));
        assertThat(
                assertThrows(NumberFormatException.class, () -> response.parseInt("X-B")).getMessage()
                        .startsWith("X-B: "),
                is(true));
        assertThrows(NumberFormatException.class, () -> response.parseInt("X-C"));
        assertThat(response.request(), nullValue());
    }

    /**
     * A good answer can be large, so it is read once. The library reads others twice, for the message of the exception.
     *
     * @throws IOException
     *             if the test fails
     */
    @Test
    public void readingTwice() throws IOException {
        Response good = new Response(200, stream("a"), Map.of());
        assertThat(good.isBodyStreamRereadable(), is(false));
        assertThat(text(good), is("a"));
        assertThat(assertThrows(IOException.class, good::bodyStream).getMessage(), is("Response body not rereadable"));
        assertThrows(RuntimeException.class, good::setBodyStreamRereadable);

        Response logged = new Response(200, stream("a"), Map.of());
        logged.setBodyStreamRereadable();
        assertThat(logged.bodyStream(), not(sameInstance(logged.bodyStream())));
        assertThat(text(logged), is("a"));

        logged.close();
        assertThat(assertThrows(IOException.class, logged::bodyStream).getMessage(), is("Response is closed"));
        assertThat(assertThrows(IOException.class, new Response(200, null, Map.of())::bodyStream).getMessage(),
                is("Response body missing, stream null"));
    }
}
