package org.kohsuke.github;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.google.common.collect.Sets;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.io.IOUtils;
import org.assertj.core.util.Objects;
import org.junit.Assert;
import org.junit.Test;
import org.kohsuke.github.GHCheckRun.Conclusion;
import org.kohsuke.github.GHOrganization.RepositoryRole;
import org.kohsuke.github.GHRepository.Visibility;
import org.kohsuke.github.internal.GHCheckRunsPage;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.hamcrest.Matchers.*;
import static org.hamcrest.core.IsInstanceOf.instanceOf;
import static org.junit.Assert.assertThrows;
import static org.kohsuke.github.GHVerification.Reason.GPGVERIFY_ERROR;
import static org.kohsuke.github.GHVerification.Reason.UNKNOWN_SIGNATURE_TYPE;

// TODO: Auto-generated Javadoc
/**
 * The Class GHRepositoryTest.
 *
 * @author Liam Newman
 */
public class GHRepositoryTest extends AbstractGitHubWireMockTest {

    private static GHRepository createOfflineRepository() throws IOException {
        return GitHub.getMappingObjectReader()
                .forType(GHRepository.class)
                .readValue("{\"name\":\"repo\",\"owner\":{\"login\":\"octo\"}}");
    }

    /**
     * Create default GHRepositoryTest instance
     */
    public GHRepositoryTest() {
    }

    /**
     * Adds the collaborators.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void addCollaborators() throws Exception {
        GHRepository repo = getRepository();
        GHUser user = getUser();
        List<GHUser> users = new ArrayList<>();

        users.add(user);
        users.add(gitHub.getUser("jimmysombrero2"));
        repo.addCollaborators(users, RepositoryRole.from(GHOrganization.Permission.PUSH));

        GHPersonSet<GHUser> collabs = repo.getCollaborators();
        GHUser colabUser = collabs.byLogin("jimmysombrero");
        assertThat(colabUser.getAvatarUrl(), equalTo("https://avatars3.githubusercontent.com/u/12157727?v=4"));
        assertThat(colabUser.getHtmlUrl().toString(), equalTo("https://github.com/jimmysombrero"));
        assertThat(colabUser.getLocation(), nullValue());

        assertThat(user.getName(), equalTo(colabUser.getName()));
    }

    /**
     * Adds the collaborators repo perm.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void addCollaboratorsRepoPerm() throws Exception {
        GHRepository repo = getRepository();
        GHUser user = getUser();

        RepositoryRole role = RepositoryRole.from(GHOrganization.Permission.PULL);
        repo.addCollaborators(role, user);

        GHPersonSet<GHUser> collabs = repo.getCollaborators();
        GHUser colabUser = collabs.byLogin("jgangemi");

        assertThat(user.getName(), equalTo(colabUser.getName()));
    }

    /**
     * Archive.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void archive() throws Exception {
        // Archive is a one-way action in the API.
        // After taking snapshot, manual state reset is required.
        snapshotNotAllowed();

        GHRepository repo = getRepository();

        assertThat(repo.isArchived(), is(false));

        repo.archive();

        assertThat(repo.isArchived(), is(true));
        assertThat(getRepository().isArchived(), is(true));
    }

    /**
     * Test demoing the issue with a user having the maintain permission on a repository.
     *
     * Test checking the permission fallback mechanism in case the Github API changes. The test was recorded at a time a
     * new permission was added by mistake. If a re-recording it is needed, you'll like have to manually edit the
     * generated mocks to get a non existing permission See
     * https://github.com/hub4j/github-api/issues/1671#issuecomment-1577515662 for the details.
     *
     * @throws IOException
     *             the exception
     */
    @Test
    public void cannotRetrievePermissionMaintainUser() throws IOException {
        GHRepository r = gitHub.getRepository("hub4j-test-org/maintain-permission-issue");
        GHPermissionType permission = r.getPermission("alecharp");
        assertThat(permission.toString(), is("UNKNOWN"));
    }

    /**
     * Check stargazers count.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void checkStargazersCount() throws Exception {
        snapshotNotAllowed();
        GHRepository repo = getTempRepository();
        int stargazersCount = repo.getStargazersCount();
        assertThat(stargazersCount, equalTo(10));
    }

    /**
     * Check watchers count.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void checkWatchersCount() throws Exception {
        snapshotNotAllowed();
        GHRepository repo = getTempRepository();
        int watchersCount = repo.getWatchersCount();
        assertThat(watchersCount, equalTo(10));
    }

    /**
     * Creates the dispatch event with client payload.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void createDispatchEventWithClientPayload() throws Exception {
        GHRepository repository = getTempRepository();
        Map<String, Object> clientPayload = new HashMap<>();
        clientPayload.put("name", "joe.doe");
        clientPayload.put("list", new ArrayList<>());
        repository.dispatch("test", clientPayload);
    }

    /**
     * Creates the dispatch event without client payload.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void createDispatchEventWithoutClientPayload() throws Exception {
        GHRepository repository = getTempRepository();
        repository.dispatch("test", null);
    }

    /**
     * Creates the secret.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void createSecret() throws Exception {
        GHRepository repo = getTempRepository();
        repo.createSecret("secret", "encrypted", "public");
    }

    /**
     * Creates the signed commit unknown signature type.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void createSignedCommitUnknownSignatureType() throws IOException {
        GHRepository repository = getRepository();

        GHTree ghTree = new GHTreeBuilder(repository).textEntry("a", "", false).create();

        GHVerification verification = repository.createCommit()
                .message("test signing")
                .withSignature("unknown")
                .tree(ghTree.getSha())
                .create()
                .getCommitShortInfo()
                .getVerification();

        assertThat(verification.getReason(), equalTo(UNKNOWN_SIGNATURE_TYPE));
    }

    /**
     * Creates the signed commit verify error.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void createSignedCommitVerifyError() throws IOException {
        GHRepository repository = getRepository();

        GHTree ghTree = new GHTreeBuilder(repository).textEntry("a", "", false).create();

        GHVerification verification = repository.createCommit()
                .message("test signing")
                .withSignature("-----BEGIN PGP SIGNATURE-----\ninvalid\n-----END PGP SIGNATURE-----")
                .tree(ghTree.getSha())
                .create()
                .getCommitShortInfo()
                .getVerification();

        assertThat(verification.getReason(), equalTo(GPGVERIFY_ERROR));
    }

    /**
     * Gets the branch URL encoded.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getBranch_URLEncoded() throws Exception {
        GHRepository repo = getRepository();
        GHBranch branch = repo.getBranch("test/#UrlEncode");
        assertThat(branch.getName(), is("test/#UrlEncode"));
    }

    /**
     * Gets the branch non existent but 200 status.
     *
     * @throws Exception
     *             the exception
     */
    // Issue #607
    @Test
    public void getBranchNonExistentBut200Status() throws Exception {
        // Manually changed the returned status to 200 so dont take a new snapshot
        this.snapshotNotAllowed();

        // This should *never* happen but with mocking it was discovered
        GHRepository repo = getRepository();
        try {
            GHBranch branch = repo.getBranch("test/NonExistent");
            fail();
        } catch (Exception e) {
            // I dont really love this but I wanted to get to the root wrapped cause
            assertThat(e, instanceOf(IOException.class));
            assertThat(e.getMessage(),
                    equalTo("Server returned HTTP response code: 200, message: '404 Not Found' for URL: "
                            + mockGitHub.apiServer().baseUrl()
                            + "/repos/hub4j-test-org/github-api/branches/test/NonExistent"));
        }
    }

    /**
     * Gets the check runs.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getCheckRuns() throws Exception {
        final int expectedCount = 8;
        // Use github-api repository as it has checks set up
        PagedIterable<GHCheckRun> checkRuns = gitHub.getOrganization("hub4j")
                .getRepository("github-api")
                .getCheckRuns("78b9ff49d47daaa158eb373c4e2e040f739df8b9");

        var endpointItems = checkRuns.withPageSize(2).items();
        var currentPage = endpointItems.getCurrentPage();
        var firstPage = Objects.castIfBelongsToType(currentPage, GHCheckRunsPage.class);
        assertThat(firstPage.getTotalCount(), equalTo(8));

        // Check if the paging works correctly
        assertThat(checkRuns.withPageSize(2).items().nextPage(), hasSize(2));

        // Check if the checkruns are all succeeded and if we got all of them
        int checkRunsCount = 0;
        for (GHCheckRun checkRun : checkRuns) {
            assertThat(checkRun.getConclusion(), equalTo(Conclusion.SUCCESS));
            checkRunsCount++;
        }
        assertThat(checkRunsCount, equalTo(expectedCount));

        // Check that we can call update on the results
        for (GHCheckRun checkRun : checkRuns) {
            checkRun.update();
        }
    }

    /**
     * Filter out the checks from a reference
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getCheckRunsWithParams() throws Exception {
        final int expectedCount = 1;
        // Use github-api repository as it has checks set up
        final Map<String, Object> params = new HashMap<>(1);
        params.put("check_name", "build-only (Java 17)");
        PagedIterable<GHCheckRun> checkRuns = gitHub.getOrganization("hub4j")
                .getRepository("github-api")
                .getCheckRuns("54d60fbb53b4efa19f3081417bfb6a1de30c55e4", params);

        // Check if the checkruns are all succeeded and if we got all of them
        int checkRunsCount = 0;
        for (GHCheckRun checkRun : checkRuns) {
            assertThat(checkRun.getConclusion(), equalTo(Conclusion.SUCCESS));
            checkRunsCount++;
        }
        assertThat(checkRunsCount, equalTo(expectedCount));
    }

    /**
     * Gets the collaborators.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getCollaborators() throws Exception {
        GHRepository repo = getRepository(gitHub);
        GHPersonSet<GHUser> collaborators = repo.getCollaborators();
        assertThat(collaborators.size(), greaterThan(0));
    }

    /**
     * Gets the commits between over 250.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getCommitsBetweenOver250() throws Exception {
        GHRepository repository = getRepository();
        int startingCount = mockGitHub.getRequestCount();
        GHCompare compare = repository.getCompare("4261c42949915816a9f246eb14c3dfd21a637bc2",
                "94ff089e60064bfa43e374baeb10846f7ce82f40");
        int actualCount = 0;
        for (GHCompare.Commit item : compare.getCommits()) {
            assertThat(item, notNullValue());
            actualCount++;
        }
        assertThat(compare.getTotalCommits(), is(283));
        assertThat(actualCount, is(250));
        assertThat(mockGitHub.getRequestCount(), equalTo(startingCount + 1));

        // Additional GHCompare checks
        assertThat(compare.getAheadBy(), equalTo(283));
        assertThat(compare.getBehindBy(), equalTo(0));
        assertThat(compare.getStatus(), equalTo(GHCompare.Status.ahead));
        assertThat(compare.getDiffUrl().toString(),
                endsWith(
                        "compare/4261c42949915816a9f246eb14c3dfd21a637bc2...94ff089e60064bfa43e374baeb10846f7ce82f40.diff"));
        assertThat(compare.getHtmlUrl().toString(),
                endsWith(
                        "compare/4261c42949915816a9f246eb14c3dfd21a637bc2...94ff089e60064bfa43e374baeb10846f7ce82f40"));
        assertThat(compare.getPatchUrl().toString(),
                endsWith(
                        "compare/4261c42949915816a9f246eb14c3dfd21a637bc2...94ff089e60064bfa43e374baeb10846f7ce82f40.patch"));
        assertThat(compare.getPermalinkUrl().toString(),
                endsWith("compare/hub4j-test-org:4261c42...hub4j-test-org:94ff089"));
        assertThat(compare.getUrl().toString(),
                endsWith(
                        "compare/4261c42949915816a9f246eb14c3dfd21a637bc2...94ff089e60064bfa43e374baeb10846f7ce82f40"));

        assertThat(compare.getBaseCommit().getSHA1(), equalTo("4261c42949915816a9f246eb14c3dfd21a637bc2"));

        assertThat(compare.getMergeBaseCommit().getSHA1(), equalTo("4261c42949915816a9f246eb14c3dfd21a637bc2"));
        // it appears this field is not present in the returned JSON. Strange.
        assertThat(compare.getMergeBaseCommit().getCommit().getSha(), nullValue());
        assertThat(compare.getMergeBaseCommit().getCommit().getUrl(),
                endsWith("/commits/4261c42949915816a9f246eb14c3dfd21a637bc2"));
        assertThat(compare.getMergeBaseCommit().getCommit().getMessage(),
                endsWith("[maven-release-plugin] prepare release github-api-1.123"));
        assertThat(compare.getMergeBaseCommit().getCommit().getAuthor().getName(), equalTo("Liam Newman"));
        assertThat(compare.getMergeBaseCommit().getCommit().getCommitter().getName(), equalTo("Liam Newman"));

        assertThat(compare.getMergeBaseCommit().getCommit().getTree().getSha(),
                equalTo("5da98090976978c93aba0bdfa550e05675543f99"));
        assertThat(compare.getMergeBaseCommit().getCommit().getTree().getUrl(),
                endsWith("/git/trees/5da98090976978c93aba0bdfa550e05675543f99"));

        assertThat(compare.getFiles().length, equalTo(300));
        assertThat(compare.getFiles()[0].getFileName(), equalTo(".github/PULL_REQUEST_TEMPLATE.md"));
        assertThat(compare.getFiles()[0].getLinesAdded(), equalTo(8));
        assertThat(compare.getFiles()[0].getLinesChanged(), equalTo(15));
        assertThat(compare.getFiles()[0].getLinesDeleted(), equalTo(7));
        assertThat(compare.getFiles()[0].getFileName(), equalTo(".github/PULL_REQUEST_TEMPLATE.md"));
        assertThat(compare.getFiles()[0].getPatch(), startsWith("@@ -1,15 +1,16 @@"));
        assertThat(compare.getFiles()[0].getPreviousFilename(), nullValue());
        assertThat(compare.getFiles()[0].getStatus(), equalTo("modified"));
        assertThat(compare.getFiles()[0].getSha(), equalTo("e4234f5f6f39899282a6ef1edff343ae1269222e"));

        assertThat(compare.getFiles()[0].getBlobUrl().toString(),
                endsWith("/blob/94ff089e60064bfa43e374baeb10846f7ce82f40/.github/PULL_REQUEST_TEMPLATE.md"));
        assertThat(compare.getFiles()[0].getRawUrl().toString(),
                endsWith("/raw/94ff089e60064bfa43e374baeb10846f7ce82f40/.github/PULL_REQUEST_TEMPLATE.md"));
    }

    /**
     * Gets the commits between paged.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getCommitsBetweenPaged() throws Exception {
        GHRepository repository = getRepository();
        int startingCount = mockGitHub.getRequestCount();
        repository.setCompareUsePaginatedCommits(true);
        GHCompare compare = repository.getCompare("4261c42949915816a9f246eb14c3dfd21a637bc2",
                "94ff089e60064bfa43e374baeb10846f7ce82f40");
        int actualCount = 0;
        for (GHCompare.Commit item : compare.getCommits()) {
            assertThat(item, notNullValue());
            actualCount++;
        }
        assertThat(compare.getTotalCommits(), is(283));
        assertThat(actualCount, is(283));
        assertThat(mockGitHub.getRequestCount(), equalTo(startingCount + 4));
    }

    /**
     * Gets the delete branch on merge.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void getDeleteBranchOnMerge() throws IOException {
        GHRepository r = getRepository();
        assertThat(r.isDeleteBranchOnMerge(), notNullValue());
    }

    /**
     * Gets the last commit status.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getLastCommitStatus() throws Exception {
        GHCommitStatus status = getRepository().getLastCommitStatus("8051615eff597f4e49f4f47625e6fc2b49f26bfc");
        assertThat(status.getId(), equalTo(9027542286L));
        assertThat(status.getState(), equalTo(GHCommitState.SUCCESS));
        assertThat(status.getContext(), equalTo("ci/circleci: build"));
    }

    /**
     * Gets the permission.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getPermission() throws Exception {
        kohsuke();
        GHRepository r = gitHub.getRepository("hub4j-test-org/test-permission");
        assertThat(r.getPermission("kohsuke"), equalTo(GHPermissionType.ADMIN));
        assertThat(r.getPermission("dude"), equalTo(GHPermissionType.READ));
        r = gitHub.getOrganization("apache").getRepository("groovy");
        try {
            r.getPermission("jglick");
            fail();
        } catch (HttpException x) {
            // x.printStackTrace(); // good
            assertThat(x.getResponseCode(), equalTo(403));
        }

        if (false) {
            // can't easily test this; there's no private repository visible to the test
            // user
            r = gitHub.getOrganization("cloudbees").getRepository("private-repo-not-writable-by-me");
            try {
                r.getPermission("jglick");
                fail();
            } catch (FileNotFoundException x) {
                x.printStackTrace(); // good
            }
        }
    }

    /**
     * Gets the post commit hooks.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getPostCommitHooks() throws Exception {
        GHRepository repo = getRepository(gitHub);
        Set<URL> postcommitHooks = setupPostCommitHooks(repo);
        assertThat(postcommitHooks, is(empty()));
    }

    /**
     * Gets the public key.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getPublicKey() throws Exception {
        GHRepository repo = getTempRepository();
        GHRepositoryPublicKey publicKey = repo.getPublicKey();
        assertThat(publicKey, notNullValue());
        assertThat(publicKey.getKey(), equalTo("test-key"));
        assertThat(publicKey.getKeyId(), equalTo("key-id"));
    }

    /**
     * Gets the ref.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getRef() throws Exception {
        GHRepository repo = getRepository();

        GHRef ghRef;

        // handle refs/*
        ghRef = repo.getRef("heads/gh-pages");
        GHRef ghRefWithPrefix = repo.getRef("refs/heads/gh-pages");

        assertThat(ghRef, notNullValue());
        assertThat(ghRef.getRef(), equalTo("refs/heads/gh-pages"));
        assertThat(ghRefWithPrefix.getRef(), equalTo(ghRef.getRef()));
        assertThat(ghRefWithPrefix.getObject().getType(), equalTo("commit"));
        assertThat(ghRefWithPrefix.getObject().getUrl().toString(),
                containsString("/repos/hub4j-test-org/github-api/git/commits/"));

        // git/refs/heads/gh-pages
        ghRef = repo.getRef("heads/gh-pages");
        assertThat(ghRef, notNullValue());
        assertThat(ghRef.getRef(), equalTo("refs/heads/gh-pages"));

        // git/refs/heads/gh
        try {
            ghRef = repo.getRef("heads/gh");
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(GHFileNotFoundException.class));
            assertThat(e.getMessage(),
                    containsString(
                            "{\"message\":\"Not Found\",\"documentation_url\":\"https://developer.github.com/v3/git/refs/#get-a-reference\"}"));
        }

        // git/refs/headz
        try {
            ghRef = repo.getRef("headz");
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(GHFileNotFoundException.class));
            assertThat(e.getMessage(),
                    containsString(
                            "{\"message\":\"Not Found\",\"documentation_url\":\"https://developer.github.com/v3/git/refs/#get-a-reference\"}"));
        }
    }

    /**
     * Gets the refs.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getRefs() throws Exception {
        GHRepository repo = getTempRepository();
        GHRef[] refs = repo.getRefs();
        assertThat(refs, notNullValue());
        assertThat(refs.length, equalTo(1));
        assertThat(refs[0].getRef(), equalTo("refs/heads/main"));
    }

    /**
     * Gets the refs empty tags.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getRefsEmptyTags() throws Exception {
        GHRepository repo = getTempRepository();
        try {
            repo.getRefs("tags");
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(GHFileNotFoundException.class));
            assertThat(e.getMessage(),
                    containsString(
                            "{\"message\":\"Not Found\",\"documentation_url\":\"https://developer.github.com/v3/git/refs/#get-a-reference\"}"));
        }
    }

    /**
     * Gets the refs heads.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void getRefsHeads() throws Exception {
        GHRepository repo = getTempRepository();
        GHRef[] refs = repo.getRefs("heads");
        assertThat(refs, notNullValue());
        assertThat(refs.length, equalTo(1));
        assertThat(refs[0].getRef(), equalTo("refs/heads/main"));
    }

    /**
     * Gets the release by tag name does not exist.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void getReleaseByTagNameDoesNotExist() throws IOException {
        GHRelease release = getRepository().getReleaseByTagName("foo-bar-baz");
        assertThat(release, nullValue());
    }

    /**
     * Gets the release by tag name exists.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void getReleaseByTagNameExists() throws IOException {
        GHRelease release = gitHub.getOrganization("github").getRepository("hub").getReleaseByTagName("v2.3.0-pre10");
        assertThat(release, notNullValue());
        assertThat(release.getTagName(), equalTo("v2.3.0-pre10"));
    }

    /**
     * Gets the release does not exist.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void getReleaseDoesNotExist() throws IOException {
        GHRelease release = gitHub.getOrganization("github").getRepository("hub").getRelease(Long.MAX_VALUE);
        assertThat(release, nullValue());
    }

    /**
     * Gets the release exists.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void getReleaseExists() throws IOException {
        GHRelease release = gitHub.getOrganization("github").getRepository("hub").getRelease(6839710);
        assertThat(release.getTagName(), equalTo("v2.3.0-pre10"));
        assertThat(release.getAuthor().getLogin(), equalTo("mislav"));
        assertThat(release.getMentionsCount(), equalTo(0));

        GHAsset asset = release.getAssets().get(0);
        assertThat(asset.getUploader().getLogin(), equalTo("mislav"));
        assertThat(asset.getDigest(), nullValue());
    }

    /**
     * Gh repository search builder fork default reset forks search terms.
     */
    @Test
    public void ghRepositorySearchBuilderForkDefaultResetForksSearchTerms() {
        GHRepositorySearchBuilder ghRepositorySearchBuilder = new GHRepositorySearchBuilder(gitHub);

        ghRepositorySearchBuilder = ghRepositorySearchBuilder.fork(GHFork.PARENT_AND_FORKS);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("fork:true")).count(), is(1L));
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("fork:")).count(), is(1L));

        ghRepositorySearchBuilder = ghRepositorySearchBuilder.fork(GHFork.FORKS_ONLY);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("fork:only")).count(), is(1L));
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("fork:")).count(), is(2L));

        ghRepositorySearchBuilder = ghRepositorySearchBuilder.fork(GHFork.PARENT_ONLY);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("fork:")).count(), is(0L));
    }

    /**
     * Gh repository search builder ignores unknown visibility.
     */
    @Test
    public void ghRepositorySearchBuilderIgnoresUnknownVisibility() {
        GHRepositorySearchBuilder ghRepositorySearchBuilder;

        GHException exception = assertThrows(GHException.class,
                () -> new GHRepositorySearchBuilder(gitHub).visibility(Visibility.UNKNOWN));
        assertThat(exception.getMessage(),
                startsWith("UNKNOWN is a placeholder for unexpected values encountered when reading data."));

        ghRepositorySearchBuilder = new GHRepositorySearchBuilder(gitHub).visibility(Visibility.PUBLIC);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("is:")).count(), is(1L));

        ghRepositorySearchBuilder = new GHRepositorySearchBuilder(gitHub).visibility(Visibility.PRIVATE);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("is:")).count(), is(1L));

        ghRepositorySearchBuilder = new GHRepositorySearchBuilder(gitHub).visibility(Visibility.INTERNAL);
        assertThat(ghRepositorySearchBuilder.terms.stream().filter(item -> item.contains("is:")).count(), is(1L));
    }

    /**
     * Checks for permission.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void hasPermission() throws Exception {
        kohsuke();
        GHRepository publicRepository = gitHub.getRepository("hub4j-test-org/test-permission");
        assertThat(publicRepository.hasPermission("kohsuke", GHPermissionType.ADMIN), equalTo(true));
        assertThat(publicRepository.hasPermission("kohsuke", GHPermissionType.WRITE), equalTo(true));
        assertThat(publicRepository.hasPermission("kohsuke", GHPermissionType.READ), equalTo(true));
        assertThat(publicRepository.hasPermission("kohsuke", GHPermissionType.NONE), equalTo(false));

        assertThat(publicRepository.hasPermission("dude", GHPermissionType.ADMIN), equalTo(false));
        assertThat(publicRepository.hasPermission("dude", GHPermissionType.WRITE), equalTo(false));
        assertThat(publicRepository.hasPermission("dude", GHPermissionType.READ), equalTo(true));
        assertThat(publicRepository.hasPermission("dude", GHPermissionType.NONE), equalTo(false));

        // also check the GHUser method
        GHUser kohsuke = gitHub.getUser("kohsuke");
        assertThat(publicRepository.hasPermission(kohsuke, GHPermissionType.ADMIN), equalTo(true));
        assertThat(publicRepository.hasPermission(kohsuke, GHPermissionType.WRITE), equalTo(true));
        assertThat(publicRepository.hasPermission(kohsuke, GHPermissionType.READ), equalTo(true));
        assertThat(publicRepository.hasPermission(kohsuke, GHPermissionType.NONE), equalTo(false));

        // check NONE on a private project
        GHRepository privateRepository = gitHub.getRepository("hub4j-test-org/test-permission-private");
        assertThat(privateRepository.hasPermission("dude", GHPermissionType.ADMIN), equalTo(false));
        assertThat(privateRepository.hasPermission("dude", GHPermissionType.WRITE), equalTo(false));
        assertThat(privateRepository.hasPermission("dude", GHPermissionType.READ), equalTo(false));
        assertThat(privateRepository.hasPermission("dude", GHPermissionType.NONE), equalTo(true));
    }

    /**
     * Checks if is disabled.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void isDisabled() throws Exception {
        GHRepository r = getRepository();

        assertThat(r.isDisabled(), is(false));
    }

    /**
     * Checks if is disabled true.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void isDisabledTrue() throws Exception {
        GHRepository r = getRepository();

        assertThat(r.isDisabled(), is(true));
    }

    /**
     * Latest repository exist.
     */
    @Test
    public void LatestRepositoryExist() {
        try {
            // add the repository that have latest release
            GHRelease release = gitHub.getRepository("kamontat/CheckIDNumber").getLatestRelease();
            assertThat(release.getTagName(), equalTo("v3.0"));
        } catch (IOException e) {
            e.printStackTrace();
            fail();
        }
    }

    /**
     * Latest repository not exist.
     */
    @Test
    public void LatestRepositoryNotExist() {
        try {
            // add the repository that `NOT` have latest release
            GHRelease release = gitHub.getRepository("kamontat/Java8Example").getLatestRelease();
            assertThat(release, nullValue());
        } catch (IOException e) {
            e.printStackTrace();
            fail();
        }
    }

    /**
     * List collaborators.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listCollaborators() throws Exception {
        GHRepository repo = getRepository();
        List<GHUser> collaborators = repo.listCollaborators().toList();
        assertThat(collaborators.size(), greaterThan(10));
    }

    /**
     * List collaborators filtered.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listCollaboratorsFiltered() throws Exception {
        GHRepository repo = getRepository();
        List<GHUser> allCollaborators = repo.listCollaborators().toList();
        List<GHUser> filteredCollaborators = repo.listCollaborators(GHRepository.CollaboratorAffiliation.OUTSIDE)
                .toList();
        assertThat(filteredCollaborators.size(), lessThan(allCollaborators.size()));
    }

    /**
     * List commit comments no comments.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listCommitCommentsNoComments() throws IOException {
        List<GHCommitComment> commitComments = getRepository()
                .listCommitComments("c413fc1e3057332b93850ea48202627d29a37de5")
                .toList();

        assertThat("Commit has no comments", commitComments.isEmpty());

        commitComments = getRepository().getCommit("c413fc1e3057332b93850ea48202627d29a37de5").listComments().toList();

        assertThat("Commit has no comments", commitComments.isEmpty());
    }

    /**
     * List commit comments some comments.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listCommitCommentsSomeComments() throws IOException {
        List<GHCommitComment> commitComments = getRepository()
                .listCommitComments("499d91f9f846b0087b2a20cf3648b49dc9c2eeef")
                .toList();

        assertThat("Two comments present", commitComments.size(), equalTo(2));
        assertThat("Comment text found",
                commitComments.stream().map(GHCommitComment::getBody).collect(Collectors.toList()),
                containsInAnyOrder("comment 1", "comment 2"));

        commitComments = getRepository().getCommit("499d91f9f846b0087b2a20cf3648b49dc9c2eeef").listComments().toList();

        assertThat("Two comments present", commitComments.size(), equalTo(2));
        assertThat("Comment text found",
                commitComments.stream().map(GHCommitComment::getBody).collect(Collectors.toList()),
                containsInAnyOrder("comment 1", "comment 2"));
    }

    /**
     * List commits between.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listCommitsBetween() throws Exception {
        GHRepository repository = getRepository();
        int startingCount = mockGitHub.getRequestCount();
        GHCompare compare = repository.getCompare("e46a9f3f2ac55db96de3c5c4706f2813b3a96465",
                "8051615eff597f4e49f4f47625e6fc2b49f26bfc");
        int actualCount = 0;
        for (GHCompare.Commit item : compare.listCommits().withPageSize(5)) {
            assertThat(item, notNullValue());
            actualCount++;
        }
        assertThat(compare.getTotalCommits(), is(9));
        assertThat(actualCount, is(9));
        assertThat(mockGitHub.getRequestCount(), equalTo(startingCount + 1));
    }

    /**
     * List commits between paginated.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listCommitsBetweenPaginated() throws Exception {
        GHRepository repository = getRepository();
        int startingCount = mockGitHub.getRequestCount();
        repository.setCompareUsePaginatedCommits(true);
        GHCompare compare = repository.getCompare("e46a9f3f2ac55db96de3c5c4706f2813b3a96465",
                "8051615eff597f4e49f4f47625e6fc2b49f26bfc");
        int actualCount = 0;
        for (GHCompare.Commit item : compare.listCommits().withPageSize(5)) {
            assertThat(item, notNullValue());
            actualCount++;
        }
        assertThat(compare.getTotalCommits(), is(9));
        assertThat(actualCount, is(9));
        assertThat(mockGitHub.getRequestCount(), equalTo(startingCount + 3));
    }

    /**
     * List contributors.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listContributors() throws IOException {
        GHRepository r = gitHub.getOrganization("hub4j").getRepository("github-api");
        int i = 0;
        boolean kohsuke = false;

        for (GHRepository.Contributor c : r.listContributors()) {
            if (c.getLogin().equals("kohsuke")) {
                assertThat(c.getContributions(), greaterThan(0));
                kohsuke = true;
            }
            if (i++ > 5) {
                break;
            }
        }

        assertThat(kohsuke, is(true));
    }

    /**
     * List contributors.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listContributorsAnon() throws IOException {
        GHRepository r = gitHub.getOrganization("hub4j").getRepository("github-api");
        int i = 0;
        boolean kohsuke = false;

        for (GHRepository.Contributor c : r.listContributors(true)) {
            if (c.getType().equals("Anonymous")) {
                assertThat(c.getContributions(), is(3));
                kohsuke = true;
            }
            if (++i > 1) {
                break;
            }
        }

        assertThat(kohsuke, is(true));
    }

    /**
     * List empty contributors.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test // Issue #261
    public void listEmptyContributors() throws IOException {
        assertThat("This list should be empty, but should return a valid empty iterable.",
                gitHub.getRepository(GITHUB_API_TEST_ORG + "/empty").listContributors(),
                is(emptyIterable()));
    }

    /**
     * List languages.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listLanguages() throws IOException {
        GHRepository r = gitHub.getRepository("hub4j/github-api");
        String mainLanguage = r.getLanguage();
        assertThat(mainLanguage, equalTo("Java"));
        Map<String, Long> languages = r.listLanguages();
        assertThat(languages.containsKey(mainLanguage), is(true));
        assertThat(languages.get("Java"), greaterThan(100000L));
    }

    /**
     * List matching refs.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listMatchingRefs() throws Exception {
        GHRepository repo = getRepository();
        List<GHRef> refs;

        // Test listing refs matching a prefix
        refs = repo.listMatchingRefs("heads").toList();
        assertThat(refs, notNullValue());
        assertThat(refs.size(), greaterThan(3));
        assertThat(refs.get(0).getRef(), equalTo("refs/heads/changes"));

        // Test with refs/ prefix
        List<GHRef> refsWithPrefix = repo.listMatchingRefs("refs/heads").toList();
        assertThat(refsWithPrefix.size(), equalTo(refs.size()));
        assertThat(refsWithPrefix.get(0).getRef(), equalTo(refs.get(0).getRef()));

        // Test with a more specific prefix
        refs = repo.listMatchingRefs("heads/gh").toList();
        assertThat(refs, notNullValue());
        assertThat(refs.size(), equalTo(1));
        assertThat(refs.get(0).getRef(), equalTo("refs/heads/gh-pages"));
    }

    /**
     * List refs.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listRefs() throws Exception {
        GHRepository repo = getRepository();

        List<GHRef> ghRefs;

        // handle refs/*
        ghRefs = repo.listRefs("heads").toList();
        List<GHRef> ghRefsWithPrefix = repo.listRefs("refs/heads").toList();

        assertThat(ghRefs, notNullValue());
        assertThat(ghRefs.size(), greaterThan(3));
        assertThat(ghRefs.get(0).getRef(), equalTo("refs/heads/changes"));
        assertThat(ghRefsWithPrefix.size(), equalTo(ghRefs.size()));
        assertThat(ghRefsWithPrefix.get(0).getRef(), equalTo(ghRefs.get(0).getRef()));

        // git/refs/heads/gh-pages
        // passing a specific ref to listRefs will fail to parse due to returning a
        // single item not an array
        try {
            ghRefs = repo.listRefs("heads/gh-pages").toList();
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(HttpException.class));
            assertThat(e.getCause(), instanceOf(JsonMappingException.class));
        }

        // git/refs/heads/gh
        ghRefs = repo.listRefs("heads/gh").toList();
        assertThat(ghRefs, notNullValue());
        assertThat(ghRefs.size(), equalTo(1));
        assertThat(ghRefs.get(0).getRef(), equalTo("refs/heads/gh-pages"));

        // git/refs/headz
        try {
            ghRefs = repo.listRefs("headz").toList();
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(GHFileNotFoundException.class));
            assertThat(e.getMessage(),
                    containsString(
                            "{\"message\":\"Not Found\",\"documentation_url\":\"https://developer.github.com/v3/git/refs/#get-a-reference\"}"));
        }
    }

    /**
     * List refs empty tags.
     */
    @Test
    public void listRefsEmptyTags() {
        try {
            GHRepository repo = getTempRepository();
            repo.listRefs("tags").toList();
            fail();
        } catch (Exception e) {
            assertThat(e, instanceOf(GHFileNotFoundException.class));
            assertThat(e.getMessage(), containsString("/repos/hub4j-test-org/temp-listRefsEmptyTags/git/refs/tags"));
        }
    }

    /**
     * List refs heads.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listRefsHeads() throws Exception {
        GHRepository repo = getTempRepository();
        List<GHRef> refs = repo.listRefs("heads").toList();
        assertThat(refs, notNullValue());
        assertThat(refs.size(), equalTo(1));
        assertThat(refs.get(0).getRef(), equalTo("refs/heads/main"));
    }

    /**
     * List releases.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listReleases() throws IOException {
        PagedIterable<GHRelease> releases = gitHub.getOrganization("github").getRepository("hub").listReleases();
        assertThat(releases, is(not(emptyIterable())));
    }

    /**
     * List stargazers.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void listStargazers() throws IOException {
        GHRepository repository = getRepository();
        assertThat(repository.listStargazers().toList(), is(empty()));

        repository = gitHub.getOrganization("hub4j").getRepository("github-api");
        Iterable<GHStargazer> stargazers = repository.listStargazers2();
        GHStargazer stargazer = stargazers.iterator().next();
        assertThat(stargazer.getStarredAt(), equalTo(Instant.ofEpochMilli(1271650383000L)));
        assertThat(stargazer.getUser().getLogin(), equalTo("nielswind"));
        assertThat(stargazer.getRepository(), sameInstance(repository));
    }

    /**
     * List tags.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listTags() throws Exception {
        GHRepository repo = getRepository();
        List<GHTag> refs = repo.listTags().withPageSize(33).toList();
        assertThat(refs, notNullValue());
        assertThat(refs.size(), greaterThan(90));
    }

    /**
     * List tags empty.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void listTagsEmpty() throws Exception {
        GHRepository repo = getTempRepository();
        List<GHTag> refs = repo.listTags().toList();
        assertThat(refs, notNullValue());
        assertThat(refs, is(empty()));
    }

    /**
     * Mark down.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void markDown() throws Exception {
        assertThat(IOUtils.toString(gitHub.renderMarkdown("**Test日本語**")).trim(),
                equalTo("<p><strong>Test日本語</strong></p>"));

        String actual = IOUtils.toString(
                gitHub.getRepository("hub4j/github-api").renderMarkdown("@kohsuke to fix issue #1", MarkdownMode.GFM));
        // System.out.println(actual);
        assertThat(actual, containsString("href=\"https://github.com/kohsuke\""));
        assertThat(actual, containsString("href=\"https://github.com/hub4j/github-api/pull/1\""));
        assertThat(actual, containsString("class=\"user-mention\""));
        assertThat(actual, containsString("class=\"issue-link "));
        assertThat(actual, containsString("to fix issue"));
    }

    /**
     * Search all public and forked repos.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void searchAllPublicAndForkedRepos() throws IOException {
        PagedSearchIterable<GHRepository> list = gitHub.searchRepositories()
                .user("t0m4uk1991")
                .visibility(GHRepository.Visibility.PUBLIC)
                .fork(GHFork.PARENT_AND_FORKS)
                .list();
        List<GHRepository> u = list.toList();
        assertThat(u.size(), is(14));
        assertThat(u.stream().filter(item -> item.getName().equals("github-api")).count(), is(1L));
        assertThat(u.stream().filter(item -> item.getName().equals("Complete-Python-3-Bootcamp")).count(), is(1L));
    }

    /**
     * Search for public forked only repos.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void searchForPublicForkedOnlyRepos() throws IOException {
        PagedSearchIterable<GHRepository> list = gitHub.searchRepositories()
                .user("t0m4uk1991")
                .visibility(GHRepository.Visibility.PUBLIC)
                .fork(GHFork.FORKS_ONLY)
                .list();
        List<GHRepository> u = list.toList();
        assertThat(u.size(), is(2));
        assertThat(u.get(0).getName(), is("github-api"));
        assertThat(u.get(1).getName(), is("Complete-Python-3-Bootcamp"));
    }

    /**
     * Search org for repositories.
     */
    @Test
    public void searchOrgForRepositories() {
        PagedSearchIterable<GHRepository> r = gitHub.searchRepositories().org("hub4j-test-org").list();
        GHRepository u = r.iterator().next();
        assertThat(u.getOwnerName(), equalTo("hub4j-test-org"));
        assertThat(r.getTotalCount(), greaterThan(0));
    }

    /**
     * Search repositories.
     */
    @Test
    public void searchRepositories() {
        PagedSearchIterable<GHRepository> r = gitHub.searchRepositories()
                .q("tetris")
                .language("assembly")
                .sort(GHRepositorySearchBuilder.Sort.STARS)
                .list();
        GHRepository u = r.iterator().next();
        // System.out.println(u.getName());
        assertThat(u.getId(), notNullValue());
        assertThat(u.getLanguage(), equalTo("Assembly"));
        assertThat(r.getTotalCount(), greaterThan(0));
    }

    /**
     * Sets the delete branch on merge.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void setDeleteBranchOnMerge() throws IOException {
        GHRepository r = getRepository();

        // enable auto delete
        r.deleteBranchOnMerge(true);

        r = gitHub.getRepository(r.getFullName());
        assertThat(r.isDeleteBranchOnMerge(), is(true));

        // flip the last value
        r.deleteBranchOnMerge(false);

        r = gitHub.getRepository(r.getFullName());
        assertThat(r.isDeleteBranchOnMerge(), is(false));
    }

    /**
     * Sets the merge options.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void setMergeOptions() throws IOException {
        // String repoName = "hub4j-test-org/test-mergeoptions";
        GHRepository r = getTempRepository();

        // at least one merge option must be selected
        // flip all the values at least once
        r.allowSquashMerge(true);

        r.allowMergeCommit(false);
        r.allowRebaseMerge(false);

        r = gitHub.getRepository(r.getFullName());
        assertThat(r.isAllowMergeCommit(), is(false));
        assertThat(r.isAllowRebaseMerge(), is(false));
        assertThat(r.isAllowSquashMerge(), is(true));

        // flip the last value
        r.allowMergeCommit(true);
        r.allowRebaseMerge(true);
        r.allowSquashMerge(false);

        r = gitHub.getRepository(r.getFullName());
        assertThat(r.isAllowMergeCommit(), is(true));
        assertThat(r.isAllowRebaseMerge(), is(true));
        assertThat(r.isAllowSquashMerge(), is(false));
    }

    /**
     * Test to check star method by verifying stargarzer count.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void starTest() throws Exception {
        String owner = "hub4j-test-org";
        GHRepository repository = getRepository();
        assertThat(repository.getOwner().getLogin(), equalTo(owner));
        assertThat(repository.getStargazersCount(), is(1));
        repository.star();
        assertThat(repository.listStargazers().toList().size(), is(2));
        repository.unstar();
        assertThat(repository.listStargazers().toList().size(), is(1));
    }

    /**
     * Subscription.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void subscription() throws Exception {
        GHRepository r = getRepository();
        assertThat(r.getSubscription(), nullValue());
        GHSubscription s = r.subscribe(true, false);
        try {

            assertThat(r, equalTo(s.getRepository()));
            assertThat(s.isIgnored(), equalTo(false));
            assertThat(s.isSubscribed(), equalTo(true));
            assertThat(s.getRepositoryUrl().toString(), containsString("/repos/hub4j-test-org/github-api"));
            assertThat(s.getUrl().toString(), containsString("/repos/hub4j-test-org/github-api/subscription"));

            assertThat(s.getReason(), nullValue());
            assertThat(s.getCreatedAt(), equalTo(Instant.ofEpochMilli(1611377286000L)));
        } finally {
            s.delete();
        }

        assertThat(r.getSubscription(), nullValue());
    }

    /**
     * Test sync of fork
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void sync() throws IOException {
        GHRepository r = getRepository();
        assertThat(r.getForksCount(), equalTo(0));
        GHBranchSync sync = r.sync("main");
        assertThat(sync.getOwner().getFullName(), equalTo("hub4j-test-org/github-api"));
        assertThat(sync.getMessage(), equalTo("Successfully fetched and fast-forwarded from upstream github-api:main"));
        assertThat(sync.getMergeType(), equalTo("fast-forward"));
        assertThat(sync.getBaseBranch(), equalTo("github-api:main"));
    }

    /**
     * Test sync of repository not a fork
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test(expected = HttpException.class)
    public void syncNoFork() throws IOException {
        GHRepository r = getRepository();
        GHBranchSync sync = r.sync("main");
        fail("Should have thrown an exception");

    }

    /**
     * Verify that a repository generated from a template loads the template, which that response leaves out.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryLoadsForGeneratedRepository() throws Exception {
        mockGitHub.apiServer()
                .stubFor(post(urlPathEqualTo("/repos/example/template/generate")).willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"full_name\":\"example/child\",\"network_count\":0}")));
        stubRepositoryDetail(200,
                "{\"full_name\":\"example/child\",\"template_repository\":{\"full_name\":\"example/template\"}}");
        GHRepository repo = gitHub.createRepository("child").fromTemplateRepository("example", "template").create();
        int requests = mockGitHub.getRequestCount();
        assertThat(repo.getTemplateRepository().getFullName(), equalTo("example/template"));
        assertThat(mockGitHub.getRequestCount(), equalTo(requests + 1));
    }

    /**
     * Verify that a nested template repository still loads its own template.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryLoadsForNestedTemplate() throws Exception {
        stubRepositoryDetail(200,
                "{\"full_name\":\"example/child\",\"network_count\":0,"
                        + "\"template_repository\":{\"full_name\":\"example/template\",\"network_count\":0}}");
        mockGitHub.apiServer()
                .stubFor(get(urlPathEqualTo("/repos/example/template"))
                        .willReturn(aResponse().withHeader("Content-Type", "application/json")
                                .withBody("{\"full_name\":\"example/template\",\"network_count\":0}")));
        GHRepository template = gitHub.getRepository("example/child").getTemplateRepository();
        int requests = mockGitHub.getRequestCount();
        assertThat(template.getTemplateRepository(), nullValue());
        assertThat(mockGitHub.getRequestCount(), equalTo(requests + 1));
    }

    /**
     * Verify that a listed repository loads its template.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryLoadsFromListedRepository() throws Exception {
        GHRepository repo = listedRepository();
        stubRepositoryDetail(200,
                "{\"full_name\":\"example/child\",\"template_repository\":{\"full_name\":\"example/template\"}}");
        int requests = mockGitHub.getRequestCount();
        assertThat(repo.getTemplateRepository().getFullName(), equalTo("example/template"));
        assertThat(mockGitHub.getRequestCount(), equalTo(requests + 1));
        assertThat(repo.getTemplateRepository().getFullName(), equalTo("example/template"));
        assertThat(mockGitHub.getRequestCount(), equalTo(requests + 1));
    }

    /**
     * Verify that a repository loaded with its full details is not fetched again when it has no template.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryNotFetchedAgainForLoadedRepository() throws Exception {
        stubRepositoryDetail(200, "{\"full_name\":\"example/child\",\"network_count\":0}");
        GHRepository repo = gitHub.getRepository("example/child");
        int requests = mockGitHub.getRequestCount();
        assertThat(repo.getTemplateRepository(), nullValue());
        assertThat(mockGitHub.getRequestCount(), equalTo(requests));
    }

    /**
     * Verify that an absent or null template is loaded only once.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryNullIsLoadedOnce() throws Exception {
        for (String detail : new String[]{ "{\"full_name\":\"example/child\"}",
                "{\"full_name\":\"example/child\",\"template_repository\":null}" }) {
            GHRepository repo = listedRepository();
            stubRepositoryDetail(200, detail);
            int requests = mockGitHub.getRequestCount();
            assertThat(repo.getTemplateRepository(), nullValue());
            assertThat(repo.getTemplateRepository(), nullValue());
            assertThat(mockGitHub.getRequestCount(), equalTo(requests + 1));
        }
    }

    /**
     * Verify that a failed template lookup can be retried.
     *
     * @throws Exception
     *             if the test request fails unexpectedly
     */
    @Test
    public void templateRepositoryRetriesAfterFailure() throws Exception {
        GHRepository repo = listedRepository();
        stubRepositoryDetail(404, "{\"message\":\"Not Found\"}");
        int requests = mockGitHub.getRequestCount();
        GHException failure = assertThrows(GHException.class, repo::getTemplateRepository);
        assertThat(failure.getCause(), instanceOf(IOException.class));
        stubRepositoryDetail(200,
                "{\"full_name\":\"example/child\",\"template_repository\":{\"full_name\":\"example/template\"}}");
        assertThat(repo.getTemplateRepository().getFullName(), equalTo("example/template"));
        assertThat(mockGitHub.getRequestCount(), equalTo(requests + 2));
    }

    /**
     * Tests reading default commit titles and messages that are missing or not known to this library.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testCommitTitlesAndMessagesMissingOrUnknown() throws Exception {
        GHRepository missing = GitHub.getMappingObjectReader().forType(GHRepository.class).readValue("{}");
        checkCommitTitlesAndMessages(missing, null, null, null, null);

        GHRepository unknown = GitHub.getMappingObjectReader()
                .forType(GHRepository.class)
                .readValue("{\"squash_merge_commit_title\":\"NEW\",\"squash_merge_commit_message\":\"NEW\","
                        + "\"merge_commit_title\":\"NEW\",\"merge_commit_message\":\"NEW\"}");
        checkCommitTitlesAndMessages(unknown,
                GHRepository.SquashMergeCommitTitle.UNKNOWN,
                GHRepository.SquashMergeCommitMessage.UNKNOWN,
                GHRepository.MergeCommitTitle.UNKNOWN,
                GHRepository.MergeCommitMessage.UNKNOWN);
    }

    /**
     * Updating string content on a branch delegates to the byte[] variant.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testContentUpdateStringWithBranch() throws Exception {
        GHRepository repo = createOfflineRepository();
        GHContent raw = GitHub.getMappingObjectReader()
                .forType(GHContent.class)
                .readValue("{\"path\":\"f.txt\",\"sha\":\"abc\"}");
        GHContent content = raw.wrap(repo);
        assertThrows(IOException.class, () -> content.update("new text", "message", "branch"));
        assertThat(Arrays.asList(content.getPath()), contains("f.txt"));
    }

    /**
     * Test create repo action variable.
     *
     * @throws IOException
     *             the exception
     */
    @Test
    public void testCreateRepoActionVariable() throws IOException {
        GHRepository repository = getRepository();
        repository.createVariable("MYNEWVARIABLE", "mynewvalue");
        GHRepositoryVariable variable = repository.getVariable("mynewvariable");
        assertThat(variable.getName(), is("MYNEWVARIABLE"));
        assertThat(variable.getValue(), is("mynewvalue"));
    }

    /**
     * Tests that the default commit titles and messages are sent when creating a repository.
     *
     * The WireMock files for this test were written by hand, not recorded. The stub only matches a request body with
     * the exact expected values.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testCreateRepositoryCommitTitlesAndMessages() throws Exception {
        String repoName = "test-repo-commit-titles-and-messages";
        cleanupRepository(GITHUB_API_TEST_ORG + '/' + repoName);

        GHRepository repository = gitHub.getOrganization(GITHUB_API_TEST_ORG)
                .createRepository(repoName)
                .squashMergeCommitTitle(GHRepository.SquashMergeCommitTitle.PR_TITLE)
                .squashMergeCommitMessage(GHRepository.SquashMergeCommitMessage.PR_BODY)
                .mergeCommitTitle(GHRepository.MergeCommitTitle.PR_TITLE)
                .mergeCommitMessage(GHRepository.MergeCommitMessage.BLANK)
                .create();

        assertThat(repository.getName(), equalTo(repoName));
        checkCommitTitlesAndMessages(repository,
                GHRepository.SquashMergeCommitTitle.PR_TITLE,
                GHRepository.SquashMergeCommitMessage.PR_BODY,
                GHRepository.MergeCommitTitle.PR_TITLE,
                GHRepository.MergeCommitMessage.BLANK);
    }

    /**
     * Adding binary content to a tree builder wraps the blob creation failure in a GHException.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testCreateTreeAddBinaryFailureIsWrapped() throws Exception {
        GHTreeBuilder builder = createOfflineRepository().createTree();
        GHException e = assertThrows(GHException.class, () -> builder.add("a/b.bin", new byte[]{ 1, 2, 3 }, false));
        assertThat(e.getMessage(), equalTo("Cannot create binary content of 'a/b.bin'"));
        assertThat(e.getCause(), instanceOf(IOException.class));
    }

    /**
     * Tests the creation of repositories with alternating visibilities for orgs.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testCreateVisibilityForOrganization() throws Exception {
        GHOrganization organization = gitHub.getOrganization(GITHUB_API_TEST_ORG);

        // can not test for internal, as test org is not assigned to an enterprise
        for (Visibility visibility : Sets.newHashSet(Visibility.PUBLIC, Visibility.PRIVATE)) {
            String repoName = String.format("test-repo-visibility-%s", visibility.toString());
            GHRepository repository = organization.createRepository(repoName).visibility(visibility).create();
            try {
                assertThat(repository.getVisibility(), is(visibility));
                assertThat(organization.getRepository(repoName).getVisibility(), is(visibility));
            } finally {
                repository.delete();
            }
        }
    }

    /**
     * Tests the creation of repositories with alternating visibilities for users.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testCreateVisibilityForUser() throws Exception {

        GHUser myself = gitHub.getMyself();

        // can not test for internal, as test org is not assigned to an enterprise
        for (Visibility visibility : Sets.newHashSet(Visibility.PUBLIC, Visibility.PRIVATE)) {
            String repoName = String.format("test-repo-visibility-%s", visibility.toString());
            boolean isPrivate = visibility.equals(Visibility.PRIVATE);
            GHRepository repository = gitHub.createRepository(repoName)
                    .private_(isPrivate)
                    .visibility(visibility)
                    .create();
            try {
                assertThat(repository.getVisibility(), is(visibility));
                assertThat(myself.getRepository(repoName).getVisibility(), is(visibility));
                // This test uses recorded data, so it also checks the values GitHub returns for a new repository
                checkCommitTitlesAndMessages(repository,
                        GHRepository.SquashMergeCommitTitle.COMMIT_OR_PR_TITLE,
                        GHRepository.SquashMergeCommitMessage.COMMIT_MESSAGES,
                        GHRepository.MergeCommitTitle.MERGE_MESSAGE,
                        GHRepository.MergeCommitMessage.PR_TITLE);
            } finally {
                repository.delete();
            }
        }
    }

    /**
     * Test delete repo action variable.
     *
     * @throws IOException
     *             the exception
     */
    @Test
    public void testDeleteRepoActionVariable() throws IOException {
        GHRepository repository = getRepository();
        GHRepositoryVariable variable = repository.getVariable("mynewvariable");
        variable.delete();
        Assert.assertThrows(GHFileNotFoundException.class, () -> repository.getVariable("mynewvariable"));
    }

    /**
     * Test get repository with visibility.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testGetRepositoryWithVisibility() throws IOException {
        snapshotNotAllowed();
        final String repoName = "test-repo-visibility";
        final GHRepository repo = getTempRepository(repoName);
        assertThat(repo.getVisibility(), equalTo(Visibility.PUBLIC));

        repo.setVisibility(Visibility.INTERNAL);
        assertThat(gitHub.getRepository(repo.getOwnerName() + "/" + repo.getName()).getVisibility(),
                equalTo(Visibility.INTERNAL));

        repo.setVisibility(Visibility.PRIVATE);
        assertThat(gitHub.getRepository(repo.getOwnerName() + "/" + repo.getName()).getVisibility(),
                equalTo(Visibility.PRIVATE));

        repo.setVisibility(Visibility.PUBLIC);
        assertThat(gitHub.getRepository(repo.getOwnerName() + "/" + repo.getName()).getVisibility(),
                equalTo(Visibility.PUBLIC));

        // deliberately bogus response in snapshot
        assertThat(gitHub.getRepository(repo.getOwnerName() + "/" + repo.getName()).getVisibility(),
                equalTo(Visibility.UNKNOWN));
    }

    /**
     * Test getRulesForBranch.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testGetRulesForBranch() throws Exception {
        GHRepository repository = gitHub.getRepository("ihrigb/node-doorbird");
        List<GHRepositoryRule> rules = repository.listRulesForBranch("main").toList();
        assertThat(rules.size(), equalTo(3));

        GHRepositoryRule rule = rules.get(0);
        assertThat(rule.getType(), is(equalTo(GHRepositoryRule.Type.DELETION)));
        assertThat(rule.getRulesetSourceType(), is(equalTo(GHRepositoryRule.RulesetSourceType.REPOSITORY)));
        assertThat(rule.getRulesetSource(), is(equalTo("ihrigb/node-doorbird")));
        assertThat(rule.getRulesetId(), is(equalTo(1170520L)));

        rule = rules.get(1);
        assertThat(rule.getType(), is(equalTo(GHRepositoryRule.Type.NON_FAST_FORWARD)));
        assertThat(rule.getRulesetSourceType(), is(equalTo(GHRepositoryRule.RulesetSourceType.REPOSITORY)));
        assertThat(rule.getRulesetSource(), is(equalTo("ihrigb/node-doorbird")));
        assertThat(rule.getRulesetId(), is(equalTo(1170520L)));

        rule = rules.get(2);
        assertThat(rule.getType(), is(equalTo(GHRepositoryRule.Type.PULL_REQUEST)));
        assertThat(rule.getRulesetSourceType(), is(equalTo(GHRepositoryRule.RulesetSourceType.REPOSITORY)));
        assertThat(rule.getRulesetSource(), is(equalTo("ihrigb/node-doorbird")));
        assertThat(rule.getRulesetId(), is(equalTo(1170520L)));

        // check parameters
        assertThat(rule.getParameter(GHRepositoryRule.Parameters.NEGATE).isPresent(), is(equalTo(false)));
        assertThat(rule.getParameter(GHRepositoryRule.Parameters.REQUIRED_APPROVING_REVIEW_COUNT).get(),
                is(equalTo(1)));
        assertThat(rule.getParameter(GHRepositoryRule.Parameters.DISMISS_STALE_REVIEWS_ON_PUSH).get(),
                is(equalTo(true)));
        assertThat(rule.getParameter(GHRepositoryRule.Parameters.REQUIRE_CODE_OWNER_REVIEW).get(), is(equalTo(false)));
    }

    /**
     * Test getters.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testGetters() throws IOException {
        GHRepository r = getTempRepository();

        assertThat(r.hasAdminAccess(), is(true));
        assertThat(r.hasDownloads(), is(true));
        assertThat(r.hasIssues(), is(true));
        assertThat(r.hasPages(), is(false));
        assertThat(r.hasProjects(), is(true));
        assertThat(r.hasPullAccess(), is(true));
        assertThat(r.hasPushAccess(), is(true));
        assertThat(r.hasWiki(), is(true));

        assertThat(r.isAllowMergeCommit(), is(true));
        assertThat(r.isAllowRebaseMerge(), is(true));
        assertThat(r.isAllowSquashMerge(), is(true));
        assertThat(r.isAllowForking(), is(false));

        String httpTransport = "https://github.com/hub4j-test-org/temp-testGetters.git";
        assertThat(r.getHttpTransportUrl(), equalTo(httpTransport));
        assertThat(r.getGitTransportUrl(), equalTo("git://github.com/hub4j-test-org/temp-testGetters.git"));
        assertThat(r.getSvnUrl(), equalTo("https://github.com/hub4j-test-org/temp-testGetters"));
        assertThat(r.getMirrorUrl(), nullValue());
        assertThat(r.getSshUrl(), equalTo("git@github.com:hub4j-test-org/temp-testGetters.git"));
        assertThat(r.getHtmlUrl().toString(), equalTo("https://github.com/hub4j-test-org/temp-testGetters"));
        assertThat(r.getOpenIssueCount(), equalTo(0));
        assertThat(r.getSubscribersCount(), equalTo(7));

        assertThat(r.getName(), equalTo("temp-testGetters"));
        assertThat(r.getFullName(), equalTo("hub4j-test-org/temp-testGetters"));
    }

    /**
     * Test getTopReferralPaths.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testGetTopReferralPaths() throws Exception {
        GHRepository repository = gitHub.getRepository("ihrigb/node-doorbird");
        List<GHRepositoryTrafficTopReferralPath> referralPaths = repository.getTopReferralPaths();
        assertThat(referralPaths.size(), greaterThan(0));
    }

    /**
     * Test getTopReferralSources.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testGetTopReferralSources() throws Exception {
        GHRepository repository = gitHub.getRepository("ihrigb/node-doorbird");
        List<GHRepositoryTrafficTopReferralSources> referralSources = repository.getTopReferralSources();
        assertThat(referralSources.size(), greaterThan(0));
    }

    /**
     * Repository hash code is derived from owner and name.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testHashCodeIsDerivedFromOwnerAndName() throws Exception {
        GHRepository a = createOfflineRepository();
        GHRepository b = createOfflineRepository();
        assertThat(a.hashCode(), equalTo("Repository:octo:repo".hashCode()));
        assertThat(a.hashCode(), equalTo(b.hashCode()));
    }

    /**
     * Test issue 162.
     *
     * @throws Exception
     *             the exception
     */
    @Test // issue #162
    public void testIssue162() throws Exception {
        GHRepository r = gitHub.getRepository("hub4j/github-api");
        List<GHContent> contents = r.getDirectoryContent("", "gh-pages");
        for (GHContent content : contents) {
            if (content.isFile()) {
                String content1 = content.getContent();
                String content2 = r.getFileContent(content.getPath(), "gh-pages").getContent();
                // System.out.println(content.getPath());
                assertThat(content2, equalTo(content1));
            }
        }
    }

    /**
     * Test getVulnerabilityAlerts.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testIsVulnerabilityAlertsEnabled() throws Exception {
        GHRepository repository = gitHub.getRepository("ihrigb/node-doorbird");
        assertThat(repository.isVulnerabilityAlertsEnabled(), is(true));
    }

    /**
     * Test searching for pull requests.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testSearchPullRequests() throws Exception {
        GHRepository repository = gitHub.getRepository("kgromov/temp-testSearchPullRequests");
        // prepare branches
        String mainHead = repository.getRef("heads/main").getObject().getSha();
        GHRef draftBranch = repository.createRef("refs/heads/draft", mainHead);
        repository.createContent()
                .content("Draft content")
                .message("test search")
                .path(draftBranch.getRef())
                .branch(draftBranch.getRef())
                .commit();
        GHRef branchToMerge = repository.createRef("refs/heads/branchToMerge", mainHead);
        GHContentUpdateResponse commit = repository.createContent()
                .content("Empty content")
                .message("test search")
                .path(branchToMerge.getRef())
                .branch(branchToMerge.getRef())
                .commit();
        // prepare pull requests
        GHPullRequest draftPR = repository.createPullRequest("Temp draft PR",
                draftBranch.getRef(),
                "refs/heads/main",
                "Hello, draft PR",
                true,
                true);
        draftPR.setLabels("test");
        GHPullRequest mergedPR = repository
                .createPullRequest("Temp merged PR", branchToMerge.getRef(), "refs/heads/main", "Hello, merged PR");
        mergedPR.setLabels("test");
        GHMyself myself = gitHub.getMyself();
        mergedPR.assignTo(myself);
        mergedPR.comment("@" + myself.getLogin() + " approved");
        mergedPR.merge("Merged test PR");
        Thread.sleep(1000);

        // search by states
        GHPullRequestSearchBuilder search = repository.searchPullRequests().isOpen().isDraft();
        PagedSearchIterable<GHPullRequest> searchResult = search.list();
        this.verifySingleResult(searchResult, draftPR);

        search = repository.searchPullRequests().isClosed().isMerged();
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        // search by dates
        LocalDate from = LocalDate.parse("2023-11-01");
        LocalDate to = LocalDate.parse("2023-11-11");
        LocalDate afterRange = LocalDate.parse("2023-11-12");

        search = repository.searchPullRequests()
                .created(from, to)
                .updated(from, to)
                .sort(GHPullRequestSearchBuilder.Sort.UPDATED);
        searchResult = search.list();
        this.verifyPluralResult(searchResult, mergedPR, draftPR);

        search = repository.searchPullRequests().merged(from, to).closed(from, to);
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        search = repository.searchPullRequests().created(to).updated(to).closed(to).merged(to);
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        search = repository.searchPullRequests()
                .createdAfter(from, false)
                .updatedAfter(from, false)
                .mergedAfter(from, true)
                .closedAfter(from, true);
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        search = repository.searchPullRequests()
                .createdBefore(afterRange, false)
                .updatedBefore(afterRange, false)
                .closedBefore(afterRange, true)
                .mergedBefore(afterRange, false);
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        // search by version control
        Map<String, GHBranch> branches = repository.getBranches();
        search = repository.searchPullRequests()
                .base(branches.get("main"))
                .head(branches.get("branchToMerge"))
                .commit(commit.getCommit().getSha());
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);

        // search by remaining filters
        search = repository.searchPullRequests()
                .titleLike("Temp")
                .sort(GHPullRequestSearchBuilder.Sort.CREATED)
                .order(GHDirection.ASC);
        searchResult = search.list();
        this.verifyPluralResult(searchResult, draftPR, mergedPR);

        search = repository.searchPullRequests().inLabels(Arrays.asList("test")).order(GHDirection.DESC);
        searchResult = search.list();
        this.verifyPluralResult(searchResult, mergedPR, draftPR);

        search = repository.searchPullRequests().assigned(myself).mentions(myself);
        searchResult = search.list();
        this.verifySingleResult(searchResult, mergedPR);
    }

    /**
     * Test set public.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testSetPublic() throws Exception {
        kohsuke();
        GHUser myself = gitHub.getMyself();
        String repoName = "test-repo-public";
        GHRepository repo = gitHub.createRepository(repoName).private_(false).create();
        try {
            assertThat(repo.isPrivate(), is(false));
            repo.setPrivate(true);
            assertThat(myself.getRepository(repoName).isPrivate(), is(true));
            repo.setPrivate(false);
            assertThat(myself.getRepository(repoName).isPrivate(), is(false));
        } finally {
            repo.delete();
        }
    }

    /**
     * Test set topics.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testSetTopics() throws Exception {
        GHRepository repo = getRepository(gitHub);

        List<String> topics = new ArrayList<>();

        topics.add("java");
        topics.add("api-test-dummy");
        repo.setTopics(topics);
        assertThat("Topics retain input order (are not sort when stored)",
                repo.listTopics(),
                contains("java", "api-test-dummy"));

        topics = new ArrayList<>();
        topics.add("ordered-state");
        topics.add("api-test-dummy");
        topics.add("java");
        repo.setTopics(topics);
        assertThat("Topics behave as a set and retain order from previous calls",
                repo.listTopics(),
                contains("java", "api-test-dummy", "ordered-state"));

        topics = new ArrayList<>();
        topics.add("ordered-state");
        topics.add("api-test-dummy");
        repo.setTopics(topics);
        assertThat("Topics retain order even when some are removed",
                repo.listTopics(),
                contains("api-test-dummy", "ordered-state"));

        topics = new ArrayList<>();
        repo.setTopics(topics);
        assertThat("Topics can be set to empty", repo.listTopics(), is(empty()));
    }

    /**
     * Test tarball.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testTarball() throws IOException {
        getTempRepository().readTar((InputStream inputstream) -> {
            return new ByteArrayInputStream(IOUtils.toByteArray(inputstream));
        }, null);
    }

    /**
     * Test update repo action variable.
     *
     * @throws IOException
     *             the exception
     */
    @Test
    public void testUpdateRepoActionVariable() throws IOException {
        GHRepository repository = getRepository();
        GHRepositoryVariable variable = repository.getVariable("MYNEWVARIABLE");
        variable.set().value("myupdatevalue");
        variable = repository.getVariable("MYNEWVARIABLE");
        assertThat(variable.getValue(), is("myupdatevalue"));
    }

    /**
     * Test update repository.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testUpdateRepository() throws Exception {
        String homepage = "https://github-api.kohsuke.org/apidocs/index.html";
        String description = "A test repository for update testing via the github-api project";

        GHRepository repo = getTempRepository();
        GHRepository.Updater builder = repo.update();

        // one merge option is always required
        GHRepository updated = builder.allowRebaseMerge(false)
                .allowSquashMerge(false)
                .deleteBranchOnMerge(true)
                .allowForking(true)
                .description(description)
                .downloads(false)
                .downloads(false)
                .homepage(homepage)
                .issues(false)
                .private_(true)
                .projects(false)
                .wiki(false)
                .done();

        assertThat(updated.isAllowMergeCommit(), is(true));
        assertThat(updated.isAllowRebaseMerge(), is(false));
        assertThat(updated.isAllowSquashMerge(), is(false));
        assertThat(updated.isDeleteBranchOnMerge(), is(true));
        assertThat(updated.isAllowForking(), is(true));
        assertThat(updated.isPrivate(), is(true));
        assertThat(updated.hasDownloads(), is(false));
        assertThat(updated.hasIssues(), is(false));
        assertThat(updated.hasProjects(), is(false));
        assertThat(updated.hasWiki(), is(false));

        assertThat(updated.getHomepage(), equalTo(homepage));
        assertThat(updated.getDescription(), equalTo(description));

        // test the other merge option and making the repo public again
        GHRepository redux = updated.update().allowMergeCommit(false).allowRebaseMerge(true).private_(false).done();

        assertThat(redux.isAllowMergeCommit(), is(false));
        assertThat(redux.isAllowRebaseMerge(), is(true));
        assertThat(redux.isPrivate(), is(false));

        String updatedDescription = "updated using set()";
        redux = redux.set().description(updatedDescription);

        assertThat(redux.getDescription(), equalTo(updatedDescription));
    }

    /**
     * Tests that every default commit title and message value is sent exactly as GitHub expects it.
     *
     * The WireMock files for this test were written by hand, not recorded. Each stub only matches a request body with
     * the exact expected values.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testUpdateRepositoryCommitTitlesAndMessages() throws Exception {
        GHRepository repo = getTempRepository();
        checkCommitTitlesAndMessages(repo,
                GHRepository.SquashMergeCommitTitle.COMMIT_OR_PR_TITLE,
                GHRepository.SquashMergeCommitMessage.COMMIT_MESSAGES,
                GHRepository.MergeCommitTitle.MERGE_MESSAGE,
                GHRepository.MergeCommitMessage.PR_TITLE);

        GHRepository updated = repo.update()
                .squashMergeCommitTitle(GHRepository.SquashMergeCommitTitle.PR_TITLE)
                .squashMergeCommitMessage(GHRepository.SquashMergeCommitMessage.PR_BODY)
                .mergeCommitTitle(GHRepository.MergeCommitTitle.PR_TITLE)
                .mergeCommitMessage(GHRepository.MergeCommitMessage.PR_BODY)
                .done();
        assertThat(updated.getFullName(), equalTo(repo.getFullName()));
        checkCommitTitlesAndMessages(updated,
                GHRepository.SquashMergeCommitTitle.PR_TITLE,
                GHRepository.SquashMergeCommitMessage.PR_BODY,
                GHRepository.MergeCommitTitle.PR_TITLE,
                GHRepository.MergeCommitMessage.PR_BODY);

        updated = repo.update()
                .squashMergeCommitTitle(GHRepository.SquashMergeCommitTitle.PR_TITLE)
                .squashMergeCommitMessage(GHRepository.SquashMergeCommitMessage.BLANK)
                .mergeCommitTitle(GHRepository.MergeCommitTitle.PR_TITLE)
                .mergeCommitMessage(GHRepository.MergeCommitMessage.BLANK)
                .done();
        assertThat(updated.getFullName(), equalTo(repo.getFullName()));
        checkCommitTitlesAndMessages(updated,
                GHRepository.SquashMergeCommitTitle.PR_TITLE,
                GHRepository.SquashMergeCommitMessage.BLANK,
                GHRepository.MergeCommitTitle.PR_TITLE,
                GHRepository.MergeCommitMessage.BLANK);

        updated = repo.update()
                .squashMergeCommitTitle(GHRepository.SquashMergeCommitTitle.COMMIT_OR_PR_TITLE)
                .squashMergeCommitMessage(GHRepository.SquashMergeCommitMessage.COMMIT_MESSAGES)
                .mergeCommitTitle(GHRepository.MergeCommitTitle.MERGE_MESSAGE)
                .mergeCommitMessage(GHRepository.MergeCommitMessage.PR_TITLE)
                .done();
        assertThat(updated.getFullName(), equalTo(repo.getFullName()));
        checkCommitTitlesAndMessages(updated,
                GHRepository.SquashMergeCommitTitle.COMMIT_OR_PR_TITLE,
                GHRepository.SquashMergeCommitMessage.COMMIT_MESSAGES,
                GHRepository.MergeCommitTitle.MERGE_MESSAGE,
                GHRepository.MergeCommitMessage.PR_TITLE);

        // set() sends a single property right away
        updated = repo.set().squashMergeCommitTitle(GHRepository.SquashMergeCommitTitle.PR_TITLE);
        assertThat(updated.getFullName(), equalTo(repo.getFullName()));
        checkCommitTitlesAndMessages(updated,
                GHRepository.SquashMergeCommitTitle.PR_TITLE,
                GHRepository.SquashMergeCommitMessage.COMMIT_MESSAGES,
                GHRepository.MergeCommitTitle.MERGE_MESSAGE,
                GHRepository.MergeCommitMessage.PR_TITLE);
    }

    /**
     * Test zipball.
     *
     * @throws IOException
     *             Signals that an I/O exception has occurred.
     */
    @Test
    public void testZipball() throws IOException {
        getTempRepository().readZip((InputStream inputstream) -> {
            return new ByteArrayInputStream(IOUtils.toByteArray(inputstream));
        }, null);
    }

    /**
     * User is collaborator.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void userIsCollaborator() throws Exception {
        GHRepository repo = getRepository();
        GHUser collaborator = repo.listCollaborators().toList().get(0);
        assertThat(repo.isCollaborator(collaborator), is(true));
    }

    private void checkCommitTitlesAndMessages(GHRepository repository,
            GHRepository.SquashMergeCommitTitle squashTitle,
            GHRepository.SquashMergeCommitMessage squashMessage,
            GHRepository.MergeCommitTitle mergeTitle,
            GHRepository.MergeCommitMessage mergeMessage) {
        assertThat(repository.getSquashMergeCommitTitle(), equalTo(squashTitle));
        assertThat(repository.getSquashMergeCommitMessage(), equalTo(squashMessage));
        assertThat(repository.getMergeCommitTitle(), equalTo(mergeTitle));
        assertThat(repository.getMergeCommitMessage(), equalTo(mergeMessage));
    }

    private GHRepository getRepository(GitHub gitHub) throws IOException {
        return gitHub.getOrganization("hub4j-test-org").getRepository("github-api");
    }

    private GHRepository listedRepository() throws IOException {
        mockGitHub.apiServer()
                .stubFor(get(urlPathEqualTo("/orgs/example"))
                        .willReturn(aResponse().withHeader("Content-Type", "application/json")
                                .withBody("{\"login\":\"example\",\"id\":1}")));
        mockGitHub.apiServer()
                .stubFor(get(urlPathEqualTo("/orgs/example/repos"))
                        .willReturn(aResponse().withHeader("Content-Type", "application/json")
                                .withBody("[{\"id\":2,\"name\":\"child\",\"full_name\":\"example/child\"}]")));
        return gitHub.getOrganization("example").listRepositories().toList().get(0);
    }

    @SuppressFBWarnings(value = "DMI_COLLECTION_OF_URLS",
            justification = "It causes a performance degradation, but we have already exposed it to the API")
    private Set<URL> setupPostCommitHooks(final GHRepository repo) {
        return new AbstractSet<URL>() {
            @Override
            public boolean add(URL url) {
                try {
                    repo.createWebHook(url);
                    return true;
                } catch (IOException e) {
                    throw new GHException("Failed to update post-commit hooks", e);
                }
            }

            @Override
            public Iterator<URL> iterator() {
                return getPostCommitHooks().iterator();
            }

            @Override
            public boolean remove(Object url) {
                try {
                    String _url = ((URL) url).toExternalForm();
                    for (GHHook h : repo.getHooks()) {
                        if (h.getName().equals("web") && h.getConfig().get("url").equals(_url)) {
                            h.delete();
                            return true;
                        }
                    }
                    return false;
                } catch (IOException e) {
                    throw new GHException("Failed to update post-commit hooks", e);
                }
            }

            @Override
            public int size() {
                return getPostCommitHooks().size();
            }

            private List<URL> getPostCommitHooks() {
                try {
                    List<URL> r = new ArrayList<>();
                    for (GHHook h : repo.getHooks()) {
                        if (h.getName().equals("web")) {
                            r.add(new URL(h.getConfig().get("url")));
                        }
                    }
                    return r;
                } catch (IOException e) {
                    throw new GHException("Failed to retrieve post-commit hooks", e);
                }
            }
        };
    }

    private void stubRepositoryDetail(int status, String body) {
        mockGitHub.apiServer()
                .stubFor(get(urlPathEqualTo("/repos/example/child")).willReturn(
                        aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body)));
    }

    private void verifyEmptyResult(PagedSearchIterable<GHPullRequest> searchResult) {
        assertThat(searchResult.getTotalCount(), is(0));
    }

    private void verifyPluralResult(PagedSearchIterable<GHPullRequest> searchResult,
            GHPullRequest expectedPR1,
            GHPullRequest expectedPR2) throws IOException {
        assertThat(searchResult.getTotalCount(), is(2));
        assertThat(searchResult.toList().get(0).getNumber(), is(expectedPR1.getNumber()));
        assertThat(searchResult.toList().get(1).getNumber(), is(expectedPR2.getNumber()));
    }

    private void verifySingleResult(PagedSearchIterable<GHPullRequest> searchResult, GHPullRequest expectedPR)
            throws IOException {
        assertThat(searchResult.getTotalCount(), is(1));
        assertThat(searchResult.toList().get(0).getNumber(), is(expectedPR.getNumber()));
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
