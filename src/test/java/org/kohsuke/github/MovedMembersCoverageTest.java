package org.kohsuke.github;

import org.junit.Test;

import java.io.IOException;
import java.net.URL;
import java.util.Arrays;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertThrows;

/**
 * Offline unit tests for small members that are otherwise not exercised by the recorded wiremock tests.
 */
public class MovedMembersCoverageTest {

    private static GHRepository offlineRepo() throws IOException {
        return GitHub.getMappingObjectReader()
                .forType(GHRepository.class)
                .readValue("{\"name\":\"repo\",\"owner\":{\"login\":\"octo\"}}");
    }

    /**
     * Updating string content on a branch delegates to the byte[] variant.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void contentUpdateStringWithBranch() throws Exception {
        GHRepository repo = offlineRepo();
        GHContent raw = GitHub.getMappingObjectReader()
                .forType(GHContent.class)
                .readValue("{\"path\":\"f.txt\",\"sha\":\"abc\"}");
        GHContent content = raw.wrap(repo);
        assertThrows(IOException.class, () -> content.update("new text", "message", "branch"));
        assertThat(Arrays.asList(content.getPath()), contains("f.txt"));
    }

    /**
     * HTTP exception built from a URL and cause.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void httpExceptionConstructors() throws Exception {
        Throwable cause = new IOException("boom");
        HttpException withUrl = new HttpException(404, "Not Found", new URL("https://example.com/x"), cause);
        assertThat(withUrl.getResponseCode(), equalTo(404));
        assertThat(withUrl.getResponseMessage(), equalTo("Not Found"));
        assertThat(withUrl.getUrl(), equalTo("https://example.com/x"));
        assertThat(withUrl.getCause(), sameInstance(cause));

        HttpException nullUrl = new HttpException(500, "Err", (URL) null, null);
        assertThat(nullUrl.getUrl(), nullValue());

        HttpException withMessage = new HttpException("msg", 403, "Forbidden", "https://example.com/y", cause);
        assertThat(withMessage.getMessage(), equalTo("msg"));
        assertThat(withMessage.getResponseCode(), equalTo(403));
        assertThat(withMessage.getResponseMessage(), equalTo("Forbidden"));
        assertThat(withMessage.getUrl(), equalTo("https://example.com/y"));
        assertThat(withMessage.getCause(), sameInstance(cause));
    }

    /**
     * Person set constructors.
     */
    @Test
    public void personSetConstructors() throws Exception {
        GHPersonSet<GHUser> sized = new GHPersonSet<>(4, 0.5f);
        assertThat(sized, empty());

        GHUser user = GitHub.getMappingObjectReader().forType(GHUser.class).readValue("{\"login\":\"octo\"}");
        GHPersonSet<GHUser> varargs = new GHPersonSet<>(user, user);
        assertThat(varargs, hasSize(1));
        assertThat(varargs, hasItem(user));
    }

    /**
     * Repository hash code is derived from owner and name.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void repositoryHashCode() throws Exception {
        GHRepository a = offlineRepo();
        GHRepository b = offlineRepo();
        assertThat(a.hashCode(), equalTo("Repository:octo:repo".hashCode()));
        assertThat(a.hashCode(), equalTo(b.hashCode()));
    }

    /**
     * Adding binary content wraps the blob creation failure in a GHException.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void treeBuilderBinaryAddFailure() throws Exception {
        GHTreeBuilder builder = offlineRepo().createTree();
        GHException e = assertThrows(GHException.class, () -> builder.add("a/b.bin", new byte[]{ 1, 2, 3 }, false));
        assertThat(e.getMessage(), equalTo("Cannot create binary content of 'a/b.bin'"));
        assertThat(e.getCause(), instanceOf(IOException.class));
    }
}
