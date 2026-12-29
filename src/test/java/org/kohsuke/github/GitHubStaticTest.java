package org.kohsuke.github;

import org.junit.Assert;
import org.junit.Test;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.internal.GitHubClient;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Locale;

import static org.hamcrest.CoreMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.core.IsInstanceOf.instanceOf;
import static org.junit.Assert.assertThrows;

// TODO: Auto-generated Javadoc
/**
 * Unit test for {@link GitHub} static helpers.
 *
 * @author Liam Newman
 */
public class GitHubStaticTest extends AbstractGitHubWireMockTest {

    private static String rawUrl(String url) {
        return GitHub.offline().createRequest().setRawUrlPath(url).build().url().toString();
    }

    /**
     * Format instant.
     *
     * @param instant
     *            the instant
     * @param format
     *            the format
     * @return the string
     */
    static String formatInstant(Instant instant, String format) {
        return formatZonedInstant(instant, format, "GMT");
    }

    /**
     * Format zoned instant.
     *
     * @param instant
     *            the instant
     * @param format
     *            the format
     * @param timeZone
     *            the time zone
     * @return the string
     */
    static String formatZonedInstant(Instant instant, String format, String timeZone) {
        return DateTimeFormatter.ofPattern(format, Locale.ENGLISH)
                .format(instant.atZone(ZoneId.of(timeZone, ZoneId.SHORT_IDS)));
    }

    /**
     * Create default GitHubStaticTest instance
     */
    public GitHubStaticTest() {
    }

    /**
     * Test from record.
     */
    @Test
    public void testFromRecord() {
        final long stableInstantEpochSeconds = 11610674762L;

        GHRateLimit rateLimit_none = GHRateLimit.fromRecord(new GHRateLimit.Record(9876,
                5432,
                (stableInstantEpochSeconds + Duration.ofMinutes(30).toMillis()) / 1000L), RateLimitTarget.NONE);

        GHRateLimit rateLimit_core = GHRateLimit.fromRecord(new GHRateLimit.Record(9876,
                5432,
                (stableInstantEpochSeconds + Duration.ofMinutes(30).toMillis()) / 1000L), RateLimitTarget.CORE);

        GHRateLimit rateLimit_search = GHRateLimit.fromRecord(new GHRateLimit.Record(19876,
                15432,
                (stableInstantEpochSeconds + Duration.ofHours(1).toMillis()) / 1000L), RateLimitTarget.SEARCH);

        GHRateLimit rateLimit_graphql = GHRateLimit.fromRecord(new GHRateLimit.Record(29876,
                25432,
                (stableInstantEpochSeconds + Duration.ofHours(2).toMillis()) / 1000L), RateLimitTarget.GRAPHQL);

        GHRateLimit rateLimit_integration = GHRateLimit.fromRecord(
                new GHRateLimit.Record(39876,
                        35432,
                        (stableInstantEpochSeconds + Duration.ofHours(3).toMillis()) / 1000L),
                RateLimitTarget.INTEGRATION_MANIFEST);

        assertThat(rateLimit_none, equalTo(rateLimit_core));
        assertThat(rateLimit_none, not(sameInstance(rateLimit_core)));
        assertThat(rateLimit_none.hashCode(), equalTo(rateLimit_core.hashCode()));
        assertThat(rateLimit_none, equalTo(rateLimit_core));

        assertThat(rateLimit_none, not(equalTo(rateLimit_search)));

        assertThat(rateLimit_none.getCore(), not(sameInstance(rateLimit_core.getCore())));

        assertThat(rateLimit_core.getRecord(RateLimitTarget.NONE), instanceOf(GHRateLimit.UnknownLimitRecord.class));
        assertThat(rateLimit_core.getRecord(RateLimitTarget.NONE),
                sameInstance(rateLimit_none.getRecord(RateLimitTarget.NONE)));

        assertThat(rateLimit_core.getRecord(RateLimitTarget.SEARCH), sameInstance(rateLimit_search.getGraphQL()));
        assertThat(rateLimit_search.getRecord(RateLimitTarget.GRAPHQL),
                sameInstance(rateLimit_graphql.getIntegrationManifest()));
        assertThat(rateLimit_graphql.getRecord(RateLimitTarget.INTEGRATION_MANIFEST),
                sameInstance(rateLimit_integration.getCore()));
        assertThat(rateLimit_integration.getRecord(RateLimitTarget.CORE), sameInstance(rateLimit_core.getSearch()));

        assertThat(rateLimit_none.getRecord(RateLimitTarget.CORE).getLimit(), equalTo(9876));
        assertThat(rateLimit_core.getRecord(RateLimitTarget.CORE).getLimit(), equalTo(9876));
        assertThat(rateLimit_search.getRecord(RateLimitTarget.SEARCH).getLimit(), equalTo(19876));
        assertThat(rateLimit_graphql.getRecord(RateLimitTarget.GRAPHQL).getLimit(), equalTo(29876));
        assertThat(rateLimit_integration.getRecord(RateLimitTarget.INTEGRATION_MANIFEST).getLimit(), equalTo(39876));

        assertThat(rateLimit_core.toString(), containsString("GHRateLimit {core {remaining=5432, limit=9876"));
        assertThat(rateLimit_core.toString(), containsString("search {remaining=999999, limit=1000000"));
    }

    /**
     * Test git hub rate limit should replace rate limit.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testGitHubRateLimitShouldReplaceRateLimit() throws Exception {

        GHRateLimit.UnknownLimitRecord.reset();
        GHRateLimit.UnknownLimitRecord.unknownLimitResetSeconds = 5;

        GHRateLimit.Record unknown0 = GHRateLimit.UnknownLimitRecord.current();

        Thread.sleep(1500);
        GHRateLimit.UnknownLimitRecord.reset();
        GHRateLimit.UnknownLimitRecord.unknownLimitResetSeconds = 5;

        // For testing, we create an new unknown.
        GHRateLimit.Record unknown1 = GHRateLimit.UnknownLimitRecord.current();

        assertThat("Valid unknown should not replace an existing one, regardless of created or reset time",
                unknown1.currentOrUpdated(unknown0),
                sameInstance(unknown1));
        assertThat("Valid unknown should not replace an existing one, regardless of created or reset time",
                unknown0.currentOrUpdated(unknown1),
                sameInstance(unknown0));

        // Sleep to make different created time
        Thread.sleep(1500);

        // To reduce object creation: There is only one valid Unknown record at a time.
        assertThat("Unknown current should should limit the creation of new unknown records",
                unknown1,
                sameInstance(GHRateLimit.UnknownLimitRecord.current()));

        long epochSeconds = Instant.now().getEpochSecond();

        GHRateLimit.Record record0 = new GHRateLimit.Record(10, 10, epochSeconds + 10L);
        GHRateLimit.Record record1 = new GHRateLimit.Record(10, 9, epochSeconds + 10L);
        GHRateLimit.Record record2 = new GHRateLimit.Record(10, 2, epochSeconds + 10L);
        GHRateLimit.Record record3 = new GHRateLimit.Record(10, 10, epochSeconds + 20L);
        GHRateLimit.Record record4 = new GHRateLimit.Record(10, 5, epochSeconds + 20L);
        GHRateLimit.Record recordExpired0 = new GHRateLimit.Record(10, 10, epochSeconds - 1L);
        GHRateLimit.Record recordExpired1 = new GHRateLimit.Record(10, 10, epochSeconds + 2L);

        // Sleep to make expired and different created time
        Thread.sleep(4000);

        GHRateLimit.Record recordWorst = new GHRateLimit.Record(Integer.MAX_VALUE, Integer.MAX_VALUE, Long.MIN_VALUE);
        GHRateLimit.Record record00 = new GHRateLimit.Record(10, 10, epochSeconds + 10L);

        GHRateLimit.Record unknownExpired0 = unknown0;
        GHRateLimit.Record unknownExpired1 = unknown1;
        unknown0 = GHRateLimit.UnknownLimitRecord.current();

        // Rate-limit records maybe created and returned in different orders.
        // We should update to the unexpired regular records over unknowns.
        // After that, we should update to the candidate if its limit is lower or its reset is later.

        assertThat("Expired unknowns should not replace another expired one, regardless of created or reset time",
                unknownExpired0.currentOrUpdated(unknownExpired1),
                sameInstance(unknownExpired0));
        assertThat("Expired unknowns should not replace another expired one, regardless of created or reset time",
                unknownExpired1.currentOrUpdated(unknownExpired0),
                sameInstance(unknownExpired1));

        assertThat("Expired unknown should not be replaced by expired earlier normal record",
                unknownExpired0.currentOrUpdated(recordExpired0),
                sameInstance(unknownExpired0));
        assertThat("Expired normal record should not be replaced an expired earlier unknown record",
                recordExpired0.currentOrUpdated(unknownExpired0),
                sameInstance(recordExpired0));

        assertThat("Expired unknown should be replaced by expired later normal record",
                unknownExpired0.currentOrUpdated(recordExpired1),
                sameInstance(recordExpired1));
        assertThat(
                "Expired later normal record should not be replaced an expired unknown record, regardless of created or reset time",
                recordExpired1.currentOrUpdated(unknownExpired0),
                sameInstance(recordExpired1));

        assertThat("Valid unknown should not be replaced by an expired unknown",
                unknown0.currentOrUpdated(unknownExpired0),
                sameInstance(unknown0));
        assertThat("Expired unknown should be replaced by valid unknown",
                unknownExpired0.currentOrUpdated(unknown0),
                sameInstance(unknown0));

        assertThat("Valid unknown should replace an expired normal record",
                recordExpired1.currentOrUpdated(unknown0),
                sameInstance(unknown0));
        assertThat("Valid unknown record should not be replaced by expired normal record",
                unknown0.currentOrUpdated(recordExpired1),
                sameInstance(unknown0));

        // In normal comparision, expiration doesn't matter
        assertThat("Expired normal should not be replaced by an earlier expired one",
                recordExpired1.currentOrUpdated(recordExpired0),
                sameInstance(recordExpired1));
        assertThat("Expired normal should be replaced by a later expired one",
                recordExpired0.currentOrUpdated(recordExpired1),
                sameInstance(recordExpired1));

        assertThat("Later worst record should be replaced by earlier record",
                recordWorst.currentOrUpdated(record0),
                sameInstance(record0));
        assertThat("Later worst record should not replace earlier",
                record0.currentOrUpdated(recordWorst),
                sameInstance(record0));

        assertThat("Equivalent record should not replace other",
                record00.currentOrUpdated(record0),
                sameInstance(record00));
        assertThat("Equivalent record should not replace other",
                record0.currentOrUpdated(record00),
                sameInstance(record0));

        assertThat("Higher limit record should be replaced by lower",
                record0.currentOrUpdated(record1),
                sameInstance(record1));
        assertThat("Higher limit record should be replaced by lower",
                record1.currentOrUpdated(record2),
                sameInstance(record2));

        assertThat("Lower limit record should not be replaced higher",
                record2.currentOrUpdated(record1),
                sameInstance(record2));

        assertThat("Lower limit record should be replaced by higher limit record with later reset",
                record2.currentOrUpdated(record3),
                sameInstance(record3));

        assertThat("Higher limit record should be replaced by lower limit record with later reset",
                record1.currentOrUpdated(record4),
                sameInstance(record4));

        assertThat("Higher limit record should not be replaced by lower limit record with earlier reset",
                record4.currentOrUpdated(record2),
                sameInstance(record4));

    }

    /**
     * Test git hub request get api URL.
     */
    @Test
    public void testGitHubRequest_getApiURL() {
        assertThat(GitHubRequest.getApiURL("github.com", "/endpoint").toString(),
                equalTo("https://api.github.com/endpoint"));

        // This URL is completely invalid but doesn't throw
        assertThat(GitHubRequest.getApiURL("github.com", "//endpoint&?").toString(),
                equalTo("https://api.github.com//endpoint&?"));

        assertThat(GitHubRequest.getApiURL("ftp://whoa.github.com", "/endpoint").toString(),
                equalTo("ftp://whoa.github.com/endpoint"));
        assertThat(GitHubRequest.getApiURL(null, "ftp://api.test.github.com/endpoint").toString(),
                equalTo("ftp://api.test.github.com/endpoint"));

        GHException e;
        e = Assert.assertThrows(GHException.class,
                () -> GitHubRequest.getApiURL("gopher://whoa.github.com", "/endpoint"));
        assertThat(e.getMessage(), equalTo("Unable to build GitHub API URL"));
        assertThat(e.getCause(), instanceOf(MalformedURLException.class));
        assertThat(e.getCause().getMessage(), equalTo("unknown protocol: gopher"));

        e = Assert.assertThrows(GHException.class, () -> GitHubRequest.getApiURL("bogus", "/endpoint"));
        assertThat(e.getCause(), instanceOf(IllegalArgumentException.class));
        assertThat(e.getCause().getMessage(), equalTo("URI is not absolute"));

        e = Assert.assertThrows(GHException.class,
                () -> GitHubRequest.getApiURL(null, "gopher://api.test.github.com/endpoint"));
        assertThat(e.getCause(), instanceOf(MalformedURLException.class));
        assertThat(e.getCause().getMessage(), equalTo("unknown protocol: gopher"));

    }

    /**
     * HTTP exception built from a URL and cause.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testHttpExceptionConstructors() throws Exception {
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
     * Test mapping reader writer.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testMappingReaderWriter() throws Exception {

        // This test ensures that data objects can be written and read in a raw form from string.
        // This behavior is completely unsupported and should not be used but given that some
        // clients, such as Jenkins Blue Ocean, have already implemented their own Jackson
        // Reader and Writer that bind this library's data objects from outside this library
        // this makes sure they don't break.

        GHRepository repo = getTempRepository();
        assertThat(repo.root(), not(nullValue()));
        assertThat(repo.getResponseHeaderFields(), not(nullValue()));

        String repoString = GitHub.getMappingObjectWriter().writeValueAsString(repo);
        assertThat(repoString, not(nullValue()));
        assertThat(repoString, containsString("testMappingReaderWriter"));

        GHRepository readRepo = GitHubClient.getMappingObjectReader((GitHubConnectorResponse) null)
                .forType(GHRepository.class)
                .readValue(repoString);

        // This should never happen if the internal method isn't used
        final GHRepository readRepoFinal = readRepo;
        assertThrows(NullPointerException.class, () -> readRepoFinal.root());
        assertThat(readRepoFinal.isOffline(), is(true));
        assertThat(readRepo.getResponseHeaderFields(), nullValue());

        readRepo = GitHub.getMappingObjectReader().forType(GHRepository.class).readValue(repoString);

        // This should never happen if the internal method isn't used
        assertThat(readRepo.getResponseHeaderFields(), nullValue());

        String readRepoString = GitHub.getMappingObjectWriter().writeValueAsString(readRepo);
        assertThat(readRepoString, equalTo(repoString));

    }

    /**
     * Test parse instant.
     */
    @Test
    public void testParseInstant() {
        assertThat(GitHubClient.parseInstant(null), nullValue());
    }

    /**
     * Test parse URL.
     *
     * @throws Exception
     *             the exception
     */
    @Test
    public void testParseURL() throws Exception {
        assertThat(GitHubClient.parseURL("https://api.github.com"), equalTo(new URL("https://api.github.com")));
        assertThat(GitHubClient.parseURL(null), nullValue());

        try {
            GitHubClient.parseURL("bogus");
            fail();
        } catch (IllegalStateException e) {
            assertThat(e.getMessage(), equalTo("Invalid URL: bogus"));
        }
    }

    /**
     * GitHub returns URLs with square brackets in the path. Java accepts brackets only in the host and the query.
     */
    @Test
    public void testRawUrlEncodesBracketsInPath() {
        assertThat(rawUrl("https://api.github.com/contents/a%20[b]/c?ref=main"),
                equalTo("https://api.github.com/contents/a%20%5Bb%5D/c?ref=main"));
        assertThat(rawUrl("https://api.github.com/contents/[a][b]"),
                equalTo("https://api.github.com/contents/%5Ba%5D%5Bb%5D"));

        // no brackets in the path, so no change
        assertThat(rawUrl("https://api.github.com/contents/a%20%5Bb%5D"),
                equalTo("https://api.github.com/contents/a%20%5Bb%5D"));
        assertThat(rawUrl("http://[::1]:8080/search?q[]=/a[b]"), equalTo("http://[::1]:8080/search?q[]=/a[b]"));
        assertThat(rawUrl("http://[::1]:8080"), equalTo("http://[::1]:8080"));
        assertThat(rawUrl("http://[::1]:8080?q=/[a]"), equalTo("http://[::1]:8080?q=/[a]"));
    }

    /**
     * Test raw url path invalid.
     */
    @Test
    public void testRawUrlPathInvalid() {
        try {
            gitHub.createRequest().setRawUrlPath("invalid.path.com");
            fail();
        } catch (GHException e) {
            assertThat(e.getMessage(), equalTo("Raw URL must start with 'http'"));
        }
    }

    /**
     * Time round trip.
     */
    @Test
    public void timeRoundTrip() {
        final long stableInstantEpochMilli = 1533721222255L;
        Instant instantNow = Instant.ofEpochMilli(stableInstantEpochMilli);

        Instant instantSeconds = instantNow.truncatedTo(ChronoUnit.SECONDS);
        Instant instantMillis = instantNow.truncatedTo(ChronoUnit.MILLIS);

        String instantFormatSlash = formatZonedInstant(instantMillis, "yyyy/MM/dd HH:mm:ss Z", "PST");
        assertThat(instantFormatSlash, equalTo("2018/08/08 02:40:22 -0700"));

        String instantFormatDash = formatInstant(instantMillis, "yyyy-MM-dd'T'HH:mm:ss'Z'");
        assertThat(instantFormatDash, equalTo("2018-08-08T09:40:22Z"));

        String instantFormatMillis = formatInstant(instantMillis, "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
        assertThat(instantFormatMillis, equalTo("2018-08-08T09:40:22.255Z"));

        String instantFormatMillisZoned = formatZonedInstant(instantMillis, "yyyy-MM-dd'T'HH:mm:ss.SSSZZZZZ", "PST");
        assertThat(instantFormatMillisZoned, equalTo("2018-08-08T02:40:22.255-07:00"));

        String instantSecondsFormatMillis = formatInstant(instantSeconds, "yyyy-MM-dd'T'HH:mm:ss.S'Z'");
        assertThat(instantSecondsFormatMillis, equalTo("2018-08-08T09:40:22.0Z"));

        String instantSecondsFormatMillisZoned = formatZonedInstant(instantSeconds,
                "yyyy-MM-dd'T'HH:mm:ss.SSSZZZZZ",
                "PST");
        assertThat(instantSecondsFormatMillisZoned, equalTo("2018-08-08T02:40:22.000-07:00"));

        String instantBadFormat = formatInstant(instantMillis, "yy-MM-dd'T'HH:mm'Z'");
        assertThat(instantBadFormat, equalTo("18-08-08T09:40Z"));

        assertThat(GitHubClient.parseInstant(GitHubClient.printInstant(instantSeconds)),
                equalTo(GitHubClient.parseInstant(GitHubClient.printInstant(instantMillis))));
        assertThat(GitHubClient.printInstant(instantSeconds), equalTo("2018-08-08T09:40:22Z"));
        assertThat(GitHubClient.printInstant(GitHubClient.parseInstant(instantFormatMillisZoned)),
                equalTo("2018-08-08T09:40:22Z"));

        assertThat(instantSeconds, equalTo(GitHubClient.parseInstant(GitHubClient.printInstant(instantSeconds))));

        // printDate will truncate to the nearest second, so it should not be equal
        assertThat(instantMillis, not(equalTo(GitHubClient.parseInstant(GitHubClient.printInstant(instantMillis)))));

        assertThat(instantSeconds, equalTo(GitHubClient.parseInstant(instantFormatSlash)));

        assertThat(instantSeconds, equalTo(GitHubClient.parseInstant(instantFormatDash)));

        // This parser does not truncate to the nearest second, so it will be equal
        assertThat(instantMillis, equalTo(GitHubClient.parseInstant(instantFormatMillis)));
        assertThat(instantMillis, equalTo(GitHubClient.parseInstant(instantFormatMillisZoned)));

        assertThat(instantSeconds, equalTo(GitHubClient.parseInstant(instantSecondsFormatMillis)));
        assertThat(instantSeconds, equalTo(GitHubClient.parseInstant(instantSecondsFormatMillisZoned)));

        try {
            GitHubClient.parseInstant(instantBadFormat);
            fail("Bad time format should throw.");
        } catch (DateTimeParseException e) {
            assertThat(e.getMessage(), equalTo("Text '" + instantBadFormat + "' could not be parsed at index 0"));
        }

        final GitHubBridgeAdapterObject bridge = new GitHubBridgeAdapterObject() {
        };
        assertThat(bridge.instantToDate(null, null), nullValue());
        assertThat(bridge.instantToDate(Instant.ofEpochMilli(stableInstantEpochMilli), null),
                equalTo(Date.from(instantNow)));
    }
}
