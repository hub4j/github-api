package org.kohsuke.github;

import org.junit.Test;

import java.io.IOException;

import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;

// TODO: Auto-generated Javadoc
/**
 * The Class GHPersonTest.
 *
 * @author Martin van Zijl
 */
public class GHPersonTest extends AbstractGitHubWireMockTest {

    /**
     * Create default GHPersonTest instance
     */
    public GHPersonTest() {
    }

    /**
     * Test fields for organization.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testFieldsForOrganization() throws Exception {
        GHRepository repo = getRepository();
        GHUser owner = repo.getOwner();
        assertThat(owner.getType(), equalTo("Organization"));
        assertThat(owner.isSiteAdmin(), notNullValue());
    }

    /**
     * Test fields for user.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testFieldsForUser() throws Exception {
        GHUser user = gitHub.getUser("kohsuke2");
        assertThat(user.getType(), equalTo("User"));
        assertThat(user.isSiteAdmin(), notNullValue());
    }

    /**
     * Person set constructors.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testPersonSetConstructors() throws Exception {
        GHPersonSet<GHUser> sized = new GHPersonSet<>(4, 0.5f);
        assertThat(sized, empty());

        GHUser user = GitHub.getMappingObjectReader().forType(GHUser.class).readValue("{\"login\":\"octo\"}");
        GHPersonSet<GHUser> varargs = new GHPersonSet<>(user, user);
        assertThat(varargs, hasSize(1));
        assertThat(varargs, hasItem(user));
    }

    private GHRepository getRepository(GitHub gitHub) throws IOException {
        return gitHub.getOrganization("hub4j-test-org").getRepository("github-api");
    }

    /**
     * Gets the repository.
     *
     * @return the repository
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    protected GHRepository getRepository() throws IOException {
        return getRepository(gitHub);
    }
}
