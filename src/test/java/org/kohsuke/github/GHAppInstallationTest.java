package org.kohsuke.github;

import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.Test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.*;

// TODO: Auto-generated Javadoc

/**
 * The Class GHAppInstallationTest.
 */
public class GHAppInstallationTest extends AbstractGHAppInstallationTest {

    /**
     * Create default GHAppInstallationTest instance
     */
    public GHAppInstallationTest() {
    }

    /**
     * Test list repositories no permissions.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testGetMarketplaceAccount() throws IOException {
        GHAppInstallation appInstallation = getAppInstallationWithToken(jwtProvider3.getEncodedAuthorization());

        GHMarketplaceAccountPlan marketplaceAccount = appInstallation.getMarketplaceAccount();
        GHMarketplacePlanTest.testMarketplaceAccount(marketplaceAccount);

        GHMarketplaceAccountPlan plan = marketplaceAccount.getPlan();
        assertThat(plan.getType(), equalTo(GHMarketplaceAccountType.ORGANIZATION));
    }

    /**
     * Listing the repositories of a user installation asks the user installation endpoint.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testListRepositoriesForUserAsksForTheUserInstallationList() throws IOException {
        snapshotNotAllowed();
        GHAppInstallation installation = userInstallation();

        PagedSearchIterable<GHRepository> repositories = installation.listRepositoriesForUser();
        List<String> names = new ArrayList<>();
        for (GHRepository repository : repositories) {
            names.add(repository.getName());
        }

        assertThat(requestedUrls(), hasItem("/user/installations/42/repositories"));
        assertThat(requestedUrls(), not(hasItem("/installation/repositories")));
        assertThat(names, contains("repo-one", "repo-two"));
        assertThat(repositories.getTotalCount(), equalTo(2));
    }

    /**
     * Listing the repositories of a user installation follows pagination links.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testListRepositoriesForUserFollowsPagination() throws IOException {
        snapshotNotAllowed();
        GHAppInstallation installation = userInstallation();

        List<String> names = new ArrayList<>();
        for (GHRepository repository : installation.listRepositoriesForUser()) {
            names.add(repository.getName());
        }

        assertThat(requestedUrls(),
                contains("/user",
                        "/user/installations",
                        "/user/installations/42/repositories",
                        "/user/installations/42/repositories?page=2"));
        assertThat(names, contains("repo-one", "repo-two", "repo-three"));
    }

    /**
     * Listing the repositories through the deprecated method keeps asking the installation token endpoint.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    @SuppressWarnings("deprecation")
    public void testListRepositoriesKeepsAskingForTheTokensOwnList() throws IOException {
        snapshotNotAllowed();
        GHAppInstallation installation = userInstallation();

        installation.listRepositories().toList();

        assertThat(requestedUrls(), hasItem("/installation/repositories"));
        assertThat(requestedUrls(), not(hasItem("/user/installations/42/repositories")));
    }

    /**
     * Test list repositories no permissions.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testListRepositoriesNoPermissions() throws IOException {
        GHAppInstallation appInstallation = getAppInstallationWithToken(jwtProvider2.getEncodedAuthorization());

        assertThat("App does not have permissions and should have 0 repositories",
                appInstallation.listRepositories().toList().isEmpty());
    }

    /**
     * Test list repositories two repos.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testListRepositoriesTwoRepos() throws IOException {
        GHAppInstallation appInstallation = getAppInstallationWithToken(jwtProvider1.getEncodedAuthorization());

        List<GHRepository> repositories = appInstallation.listRepositories().toList();

        assertThat(repositories.size(), equalTo(2));
        assertThat(repositories.stream().map(GHRepository::getName).toArray(),
                arrayContainingInAnyOrder("empty", "test-readme"));
    }

    /**
     * Test list installations, and one of the installations has been suspended.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testListSuspendedInstallation() throws IOException {
        GHAppInstallation appInstallation = getAppInstallationWithToken(jwtProvider1.getEncodedAuthorization());

        final GHUser suspendedBy = appInstallation.getSuspendedBy();
        assertThat(suspendedBy.getLogin(), equalTo("gilday"));

        final Instant suspendedAt = appInstallation.getSuspendedAt();
        final Instant expectedSuspendedAt = LocalDateTime.of(2024, Month.FEBRUARY, 26, 2, 43, 12)
                .toInstant(ZoneOffset.UTC);
        assertThat(suspendedAt, equalTo(expectedSuspendedAt));
    }

    private List<String> requestedUrls() {
        return mockGitHub.apiServer()
                .findAll(RequestPatternBuilder.allRequests())
                .stream()
                .map(LoggedRequest::getUrl)
                .collect(Collectors.toList());
    }

    private GHAppInstallation userInstallation() throws IOException {
        return gitHub.getMyself().getAppInstallations().toList().get(0);
    }

}
