package org.kohsuke.github;

import org.apache.commons.io.IOUtils;
import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.assertThrows;

/** Tests reading content returned by the Contents API. */
public class GHContentTest {

    private static class Fixture {
        final String metadata;
        int rawStatus = 200;
        final List<GitHubConnectorRequest> requests = new ArrayList<>();

        Fixture(String metadata) {
            this.metadata = metadata;
        }

        GHRepository repository() throws IOException {
            GitHub github = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
                requests.add(request);
                if (request.url().getPath().equals("/repos/owner/repo")) {
                    return response(request, 200, "{\"full_name\":\"owner/repo\"}".getBytes(StandardCharsets.UTF_8));
                }
                if (request.url().getPath().equals("/repos/owner/repo/contents/dir")) {
                    String listing = "{\"type\":\"file\",\"path\":\"dir/file\",\"url\":\"" + CONTENT_URL + "\"}";
                    return response(request, 200, ("[" + listing + "]").getBytes(StandardCharsets.UTF_8));
                }
                if ("application/vnd.github.raw".equals(request.header("Accept"))) {
                    return response(request, rawStatus, RAW);
                }
                return response(request, 200, metadata.getBytes(StandardCharsets.UTF_8));
            }).build();
            return github.getRepository("owner/repo");
        }
    }
    private static final String API = "https://api.github.com/repos/owner/repo";
    private static final String CONTENT_URL = API + "/contents/dir/file?ref=feature";

    private static final byte[] RAW = { 0, (byte) 0xff, 10 };

    private static String file(String encoding, String content, long size) {
        return "{\"type\":\"file\",\"path\":\"dir/file\",\"sha\":\"link-sha\"," + "\"url\":\"" + CONTENT_URL
                + "\",\"encoding\":\"" + encoding + "\"," + "\"content\":\"" + content + "\",\"size\":" + size + "}";
    }

    private static GitHubConnectorResponse response(GitHubConnectorRequest request, int status, byte[] body) {
        return new GitHubConnectorResponse.ByteArrayResponse(request, status, Collections.emptyMap()) {
            @Override
            protected InputStream rawBodyStream() {
                return new ByteArrayInputStream(body);
            }
        };
    }

    /**
     * Create default GHContentTest instance
     */
    public GHContentTest() {
    }

    /**
     * Large files use the raw Contents endpoint, retaining the original ref.
     *
     * @throws Exception
     *             if the test request fails
     */
    @Test
    public void readLargeFile() throws Exception {
        Fixture fixture = new Fixture(file("none", "", 1048577));
        GHContent content = fixture.repository().getFileContent("dir/file", "feature");
        assertThat(IOUtils.toByteArray(content.read()), equalTo(RAW));
        assertThat(fixture.requests.size(), equalTo(3));
        GitHubConnectorRequest raw = fixture.requests.get(2);
        assertThat(raw.url().toString(), equalTo(CONTENT_URL));
        assertThat(raw.header("Accept"), equalTo("application/vnd.github.raw"));
    }

    /**
     * A file listed without content is refreshed before deciding how to read it.
     *
     * @throws Exception
     *             if the test request fails
     */
    @Test
    public void readLargeFileFromDirectoryListing() throws Exception {
        Fixture fixture = new Fixture(file("none", "", 1048577));
        GHRepository repository = fixture.repository();
        GHContent content = repository.getDirectoryContent("dir", "feature").get(0);
        assertThat(IOUtils.toByteArray(content.read()), equalTo(RAW));
        assertThat(fixture.requests.size(), equalTo(4));
    }

    /**
     * Raw Contents follows a symlink to a file, and HTTP failures propagate.
     *
     * @throws Exception
     *             if the test request fails
     */
    @Test
    public void readLargeSymlinkTargetAndPropagateFailure() throws Exception {
        String linkUrl = API + "/contents/dir/link?ref=feature";
        String metadata = file("none", "", 1048577).replace(CONTENT_URL, linkUrl).replace("dir/file", "dir/link");
        Fixture fixture = new Fixture(metadata);
        GHContent content = fixture.repository().getFileContent("dir/link", "feature");
        assertThat(IOUtils.toByteArray(content.read()), equalTo(RAW));
        assertThat(fixture.requests.get(2).url().toString(), equalTo(linkUrl));
        fixture.rawStatus = 404;
        assertThrows(IOException.class, content::read);
    }

    /**
     * Only files are requested as raw content.
     *
     * @throws Exception
     *             if the test request fails
     */
    @Test
    public void readNonFileDoesNotRequestRawContent() throws Exception {
        Fixture fixture = new Fixture(file("none", "", 0).replace("\"type\":\"file\"", "\"type\":\"submodule\""));
        GHContent content = fixture.repository().getFileContent("dir/file", "feature");
        assertThrows(UnsupportedOperationException.class, content::read);
        assertThat(fixture.requests.size(), equalTo(2));
    }

    /**
     * Small files continue to use the inline base64 content.
     *
     * @throws Exception
     *             if the test request fails
     */
    @Test
    public void readSmallFile() throws Exception {
        Fixture fixture = new Fixture(file("base64", "AP8K", 3));
        GHContent content = fixture.repository().getFileContent("dir/file", "feature");
        assertThat(IOUtils.toByteArray(content.read()), equalTo(RAW));
        assertThat(fixture.requests.size(), equalTo(2));
    }
}
