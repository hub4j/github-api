package org.kohsuke.github;

import org.apache.commons.io.IOUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Checks the values sent to GitHub when the default locale has its own rules for the case of "i".
 */
public class DefaultLocaleTest {

    /**
     * Create default DefaultLocaleTest instance
     */
    public DefaultLocaleTest() {
    }

    private GitHub gitHub;
    private Locale originalLocale;
    private String sentBody;
    private String sentQuery;

    /**
     * Restores the default locale.
     */
    @After
    public void restoreLocale() {
        Locale.setDefault(originalLocale);
    }

    /**
     * Sets a Turkish default locale and records the body of each request.
     *
     * @throws IOException
     *             if the client cannot be created
     */
    @Before
    public void setTurkishLocale() throws IOException {
        originalLocale = Locale.getDefault();
        Locale.setDefault(new Locale("tr", "TR"));
        gitHub = new GitHubBuilder().withConnector((GitHubConnectorRequest request) -> {
            sentQuery = request.url().getQuery();
            if (request.hasBody()) {
                sentBody = IOUtils.toString(request.body(), StandardCharsets.UTF_8);
            }
            return new GitHubConnectorResponse.ByteArrayResponse(request, 200, Collections.emptyMap()) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(
                            "{\"id\":1,\"login\":\"o\",\"items\":[]}".getBytes(StandardCharsets.UTF_8));
                }
            };
        }).build();
    }

    /**
     * Test the text form of enums that GitHub reads in lowercase or capitalized.
     */
    @Test
    public void testEnumText() {
        assertThat(GHCheckRun.Conclusion.ACTION_REQUIRED.toString(), equalTo("action_required"));
        assertThat(GHCheckRun.Status.IN_PROGRESS.toString(), equalTo("in_progress"));
        assertThat(GHEvent.ISSUES.symbol(), equalTo("issues"));
        assertThat(GHMarketplaceAccountType.ORGANIZATION.symbol(), equalTo("Organization"));
        assertThat(GHReleaseBuilder.MakeLatest.LEGACY.toString(), equalTo("legacy"));
        assertThat(GHRepositorySelection.SELECTED.symbol(), equalTo("selected"));
        assertThat(GHTargetType.ORGANIZATION.symbol(), equalTo("Organization"));
    }

    /**
     * Test the merge filter of a commit search.
     */
    @Test
    public void testMergeSearch() {
        gitHub.searchCommits().merge(true).list().iterator().hasNext();

        assertThat(sentQuery, equalTo("q=merge%3Atrue"));
    }

    /**
     * Test the role of a new organization member.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void testOrganizationRole() throws IOException {
        gitHub.getOrganization("o").add(gitHub.getUser("o"), GHOrganization.Role.ADMIN);

        assertThat(sentBody, equalTo("{\"role\":\"admin\"}"));
    }

    /**
     * Test the organization permission of a project.
     *
     * @throws IOException
     *             if a request fails
     */
    @Test
    public void testProjectOrganizationPermission() throws IOException {
        gitHub.getProject(1).setOrganizationPermission(GHPermissionType.WRITE);

        assertThat(sentBody, equalTo("{\"organization_permission\":\"write\"}"));
    }

    /**
     * Test the role made from a permission.
     */
    @Test
    public void testRepositoryRole() {
        assertThat(GHOrganization.RepositoryRole.from(GHOrganization.Permission.TRIAGE).toString(), equalTo("triage"));
    }
}
