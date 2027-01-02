package org.kohsuke.github.v2;

import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import org.apache.commons.io.IOUtils;
import org.junit.Test;
import org.kohsuke.github.v2.internal.records.InstallationTokenRecord;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests GitHub Apps, the marketplace, licenses, Markdown, the addresses and limits of GitHub, and the SBOM.
 */
public class V2AppsTest extends V2TestBase {

    private static final String APP = "'id':11,'slug':'helper','client_id':'Iv1.a','name':'Helper','description':null,"
            + "'external_url':'','html_url':'https://github.com/apps/helper','owner':{'id':2,'login':'o'},"
            + "'permissions':{'contents':'read','issues':'write'},'events':['push']";

    private static final String INSTALLATION = "{'id':7,'app_id':11,'app_slug':'helper','account':{'id':2,'login':'o'},"
            + "'permissions':{'contents':'write'},'repository_selection':'all','suspended_at':null}";

    private static final String MIT = "'key':'mit','name':'MIT License','spdx_id':'MIT','url':'" + API
            + "/licenses/mit'";

    private static final String PLAN = "{'url':'" + API
            + "/marketplace_listing/plans/9','id':9,'number':3,'name':'Pro',"
            + "'price_model':'FLAT_RATE','has_free_trial':false,'unit_name':null,'monthly_price_in_cents':1099,"
            + "'state':'published','bullets':['Fast']}";

    private static final String ACCOUNT = "'id':4,'login':'o','type':'Organization','url':'" + API + "/orgs/o',"
            + "'organization_billing_email':'billing@example.com'";

    private static final String CUSTOMER = "{" + ACCOUNT + ",'marketplace_pending_change':null,'marketplace_purchase':{"
            + "'billing_cycle':'monthly','next_billing_date':'2026-02-01T00:00:00.000Z','unit_count':null,"
            + "'on_free_trial':false,'free_trial_ends_on':null,'is_installed':true,'plan':" + PLAN + "}}";

    private static final String LICENSE_FILE = "{'type':'file','name':'LICENSE','path':'LICENSE','sha':'f1','size':5,"
            + "'url':'" + API + "/repos/o/r/contents/LICENSE?ref=main','encoding':'base64','content':'aGVs\\nbG8=',";

    private static final String REPORT = "/repos/o/r/dependency-graph/sbom/fetch-report/a-b";

    private static final InputStreamFunction<String> TEXT = in -> IOUtils.toString(in, StandardCharsets.UTF_8);

    /** The apps that can push to a branch are objects, not only names. */
    @Test
    public void actors() {
        answers.put("GET /repos/o/r/branches/main/protection",
                "{'url':'" + API + "/repos/o/r/branches/main/protection','restrictions':{'apps':[{" + APP + "}]}}");
        GHBranchProtection protection = gitHub.repository("o/r").branch("main").protection().read();
        assertThat(protection.getRestrictions().getApps(), contains(isAddressEqualTo(gitHub.app("helper"))));
        assertThat(protection.getRestrictions().getApps().get(0).getName(), is("Helper"));
    }

    /** The check of an address passes for a GitHub API, and says what is wrong otherwise. */
    @Test
    public void addressOfTheApi() {
        answers.put("GET /", "{'rate_limit_url':'" + API + "/rate_limit'}");
        gitHub.checkApiUrlValidity();
        assertThat(requests, sent("GET /"));

        answers.put("GET /", "<html></html>");
        assertThrows(GHException.class, gitHub::checkApiUrlValidity);

        answers.clear();
        statuses.put("GET /", 401);
        assertThat(assertThrows(HttpException.class, gitHub::checkApiUrlValidity).getStatusCode(), is(401));
    }

    /**
     * A new app comes with secrets. They are in the JSON, for a caller who stores it, and in no text for a log.
     *
     * @throws IOException
     *             if the JSON does not fit
     */
    @Test
    public void appFromManifest() throws IOException {
        answers.put("POST /app-manifests/c0de/conversions",
                "{" + APP + ",'client_secret':'s1','webhook_secret':'s2','pem':'s3'}");
        GHAppFromManifest app = gitHub.appManifest("c0de").createApp();

        assertThat(app.getClientId(), is("Iv1.a"));
        assertThat(app.getClientSecret(), is("s1"));
        assertThat(app.getWebhookSecret(), is("s2"));
        assertThat(app.getPem(), is("s3"));
        assertThat(app.toString(), is("GHAppFromManifest(/apps/helper)"));
        assertThat(app.record().toString(), is("AppFromManifestRecord(secret)"));

        String stored = GitHub.getMappingObjectWriter(ObjectWriter.class).writeValueAsString(app);
        GHAppFromManifest restored = GitHub.getMappingObjectReader(ObjectReader.class)
                .forType(GHAppFromManifest.class)
                .readValue(stored);
        assertThat(restored.getPem(), is("s3"));
        assertThat(restored.record(), equalTo(app.record()));
    }

    /** The app of the credentials has an address of its own, and what it returns has the public one. */
    @Test
    public void appReadsItself() {
        answers.put("GET /app", "{" + APP + ",'installations_count':5}");
        answers.put("GET /apps/helper", "{" + APP + "}");
        GHApp app = gitHub.app().read();

        assertThat(app.getInstallationsCount(), is(5));
        assertThat(app.getPermissions(), is(Map.of("contents", "read", "issues", "write")));
        assertThat(app.getEvents(), contains("push"));
        assertThat("an owner need not enter a home page", app.getExternalUrl(), is(URI.create("")));
        assertThat(app, isAddressEqualTo(gitHub.app("helper")));
        assertThat(app, is(not(gitHub.app())));
        assertThat("only the app itself sees the count", app.read().getInstallationsCount(), nullValue());
        assertThat(requests, sent("GET /app", "GET /apps/helper"));
    }

    /** An account without the app has no installation, and a webhook has one that the app can use at once. */
    @Test
    public void installationCanBeMissing() {
        assertThat(gitHub.organization("other").installation().readOptional(), is(Optional.empty()));

        answers.put("POST /app/installations/7/access_tokens", "{'token':'ghs_1','permissions':{}}");
        answers.put("DELETE /app/installations/7", "");
        GHEventPayload payload = gitHub.parse("{\"installation\":{\"id\":7}}", GHEventPayload.class);
        assertThat(payload.getInstallation().getPermissions(), nullValue());
        assertThat("all repositories", payload.getInstallation().tokens().create().getRepositories(), nullValue());
        payload.getInstallation().delete();
        assertThat(requests.get(requests.size() - 1), is("DELETE /app/installations/7"));
    }

    /** An app lists who has it and who asks for it. A user and a token see their own part. */
    @Test
    public void installationsAreListed() {
        answers.put("GET /app/installations", "[" + INSTALLATION + "]");
        answers.put("GET /app/installations?since=2026-01-02T03%3A04%3A05Z", "[]");
        answers.put("GET /app/installation-requests",
                "[{'id':3,'account':{'id':2,'login':'o'},'requester':{'id':5,'login':'octocat'},"
                        + "'created_at':'2026-01-02T03:04:05Z'}]");
        answers.put("GET /user/installations", "{'total_count':1,'installations':[" + INSTALLATION + "]}");
        answers.put("GET /installation/repositories",
                "{'total_count':1,'repository_selection':'selected','repositories':[{" + REPO + "}]}");
        answers.put("GET /installation/repositories?per_page=1", "{'total_count':12,'repositories':[{" + REPO + "}]}");

        assertThat(gitHub.app().installations().items().toList(),
                contains(isAddressEqualTo(gitHub.app().installation(7))));
        assertThat(gitHub.app().installations().query(q -> q.since(Instant.parse("2026-01-02T03:04:05Z"))).toList(),
                empty());
        GHInstallationRequest request = gitHub.app().installationRequests().items().iterator().next();
        assertThat(request.getRequester(), isAddressEqualTo(gitHub.user("octocat")));
        assertThat(request.getAccount().getLogin(), is("o"));
        assertThat("a request has no address", request.toString(), is("GHInstallationRequest(no address)"));
        assertThat(gitHub.myself().installations().items().toList(),
                contains(isAddressEqualTo(gitHub.app().installation(7))));
        assertThat(gitHub.installation().repositories().items().toList(),
                contains(isAddressEqualTo(gitHub.repository("o/r"))));
        assertThat(gitHub.installation().repositories().readTotalCount(), is(12L));
    }

    /** The license file is a file, so its text can change. */
    @Test
    public void licenseFile() {
        answers.put("GET /repos/o/r/license", LICENSE_FILE + "'license':{" + MIT + "}}");
        answers.put("PUT /repos/o/r/contents/LICENSE", "{'commit':{'sha':'c2'}}");
        GHLicenseFile file = repository.license().read();
        assertThat(file.getLicense(), isAddressEqualTo(gitHub.license("mit")));
        assertThat(new String(file.getContent(), StandardCharsets.UTF_8), is("hello"));
        assertThat(file, isAddressEqualTo(repository.file("LICENSE").at("main")));
        assertThat(file.update("Year", new byte[0]).getCommitSha(), is("c2"));
        assertThat(requests.get(1),
                sentOne("PUT /repos/o/r/contents/LICENSE {\"message\":\"Year\",\"content\":\"\",\"sha\":\"f1\","
                        + "\"branch\":\"main\"}"));

        answers.put("GET /repos/o/r/license", "hello");
        accepts.clear();
        assertThat(repository.license().readRaw(TEXT), is("hello"));
        assertThat(accepts, contains("application/vnd.github.raw+json"));
        assertThat(gitHub.repository("o/none").license().readOptional(), is(Optional.empty()));
    }

    /** The license of a repository is a reference to the full one, except when GitHub does not know it. */
    @Test
    public void licenses() {
        answers.put("GET /licenses?featured=true", "[{" + MIT + "}]");
        answers.put("GET /licenses/mit",
                "{" + MIT + ",'html_url':'http://choosealicense.com/licenses/mit/','body':'MIT [year]',"
                        + "'conditions':['include-copyright'],'featured':true}");
        answers.put("GET /repos/o/r", "{" + REPO + ",'license':{" + MIT + "}}");
        GHLicenseSummary found = gitHub.licenses().query(q -> q.featured(true)).iterator().next();
        GHLicense license = found.read();
        assertThat(license.getBody(), is("MIT [year]"));
        assertThat(license.getConditions(), contains("include-copyright"));
        assertThat("GitHub left them out", license.getPermissions(), nullValue());

        assertThat(repository.read().getLicense(), isAddressEqualTo(gitHub.license("mit")));
        assertThat(license, isAddressEqualTo(found));

        GHLicenseSummary other = gitHub.parse("{\"key\":\"other\",\"name\":\"Other\",\"url\":null}",
                GHLicenseSummary.class);
        assertThat(other.getKey(), is("other"));
        assertThat(assertThrows(GHException.class, other::read).getMessage(),
                is("GitHub sent no address for this GHLicenseSummary"));
    }

    /** GitHub counts new apps from manifests by themselves. */
    @Test
    public void manifestAsksForItsRateLimit() {
        List<RateLimitTarget> checked = new ArrayList<>();
        GitHubBuilder builder = new GitHubBuilder().withConnector(request -> new Response(request,
                request.url().getPath().equals("/rate_limit") ? 404 : 200,
                "{\"slug\":\"a\"}",
                Map.of()));
        for (RateLimitTarget target : RateLimitTarget.values()) {
            builder.withRateLimitChecker((limit, count) -> checked.add(target) && false, target);
        }
        assertThat(builder.build().appManifest("code").createApp().getSlug(), is("a"));
        assertThat(checked, contains(RateLimitTarget.INTEGRATION_MANIFEST));
    }

    /** Markdown goes out as JSON, and HTML comes back as it is. */
    @Test
    public void markdown() {
        answers.put("POST /markdown", "<p>caf\u00e9</p>");
        assertThat(gitHub.markdown().render("caf\u00e9"), is("<p>caf\u00e9</p>"));
        gitHub.markdown().render("#42", m -> m.mode(GHMarkdownOptions.Mode.GFM).context("o/r"));
        assertThat(requests,
                sent("POST /markdown {\"text\":\"caf\u00e9\"}",
                        "POST /markdown {\"mode\":\"gfm\",\"context\":\"o/r\",\"text\":\"#42\"}"));

        answers.clear();
        statuses.put("POST /markdown", 403);
        assertThat(assertThrows(HttpException.class, () -> gitHub.markdown().render("x")).getStatusCode(), is(403));
    }

    /** A plan leads to its customers, and a customer to the plan. */
    @Test
    public void marketplace() {
        answers.put("GET /marketplace_listing/plans", "[" + PLAN + "]");
        answers.put("GET /marketplace_listing/plans/9/accounts?sort=updated&direction=asc", "[" + CUSTOMER + "]");
        answers.put("GET /marketplace_listing/accounts/4",
                CUSTOMER.replace("'marketplace_pending_change':null",
                        "'marketplace_pending_change':{'id':12,'effective_date':'2026-02-01T00:00:00Z','unit_count':8,"
                                + "'plan':" + PLAN + "}"));
        GHMarketplacePlan plan = gitHub.marketplace().plans().items().iterator().next();
        assertThat(plan, isAddressEqualTo(gitHub.marketplace().plan(9)));
        assertThat(plan.getPriceModel(), is(GHMarketplacePriceModel.FLAT_RATE));
        assertThat(plan.getUnitName(), nullValue());

        GHMarketplaceAccount customer = plan.accounts()
                .query(q -> q.sort(GHMarketplaceAccountQuery.Sort.UPDATED).direction(GHDirection.ASC))
                .iterator()
                .next();
        assertThat(customer.getLogin(), is("o"));
        assertThat(customer.getType(), is(GHUserType.ORGANIZATION));
        assertThat(customer.getPendingChange(), nullValue());
        assertThat(customer.getPurchase().getNextBillingDate(), is(Instant.parse("2026-02-01T00:00:00Z")));
        assertThat(customer.getPurchase().getPlan(), is(plan));

        GHMarketplacePendingChange change = customer.read().getPendingChange();
        assertThat(change.getUnitCount(), is(8));
        assertThat(change.getPlan(), is(plan));
        assertThat("this account has no plan", gitHub.marketplace().account(5).readOptional(), is(Optional.empty()));
    }

    /** The user sees their own purchases, without a way to read them again. */
    @Test
    public void marketplacePurchases() {
        answers.put("GET /user/marketplace_purchases",
                "[{'billing_cycle':'yearly','next_billing_date':'2026-01-01T00:00:00.000+13:00','unit_count':null,"
                        + "'account':{" + ACCOUNT + "},'plan':" + PLAN + "}]");
        GHMyMarketplacePurchase purchase = gitHub.myself().marketplacePurchases().items().iterator().next();
        assertThat(purchase.getNextBillingDate(), is(Instant.parse("2025-12-31T11:00:00Z")));
        assertThat(purchase.getAccount(), isAddressEqualTo(gitHub.marketplace().account(4)));
        assertThat(purchase.getPlan().getName(), is("Pro"));
    }

    /** GitHub sends the IP addresses, and Enterprise servers leave some out. */
    @Test
    public void meta() {
        answers.put("GET /meta",
                "{'verifiable_password_authentication':false,'hooks':['192.0.2.0/24'],"
                        + "'ssh_key_fingerprints':{'SHA256_ED25519':'abc'},"
                        + "'domains':{'website':['*.example.com'],'actions_inbound':{'full_domains':['example.com']}}}");
        GHMeta meta = gitHub.meta().read();
        assertThat(meta.getHooks(), contains("192.0.2.0/24"));
        assertThat(meta.getDependabot(), nullValue());
        assertThat(meta.getSshKeyFingerprints(), is(Map.of("SHA256_ED25519", "abc")));
        assertThat(meta.getDomains().getWebsite(), contains("*.example.com"));
        assertThat(meta.getDomains().getActionsInboundFullDomains(), contains("example.com"));
        assertThat(meta.getDomains().getArtifactAttestationsServices(), nullValue());
    }

    /** GitHub sends the end of a period in seconds. Enterprise servers without limits answer with 404. */
    @Test
    public void rateLimit() {
        assertThat(gitHub.rateLimit().readOptional(), is(Optional.empty()));
        answers.put("GET /rate_limit",
                "{'resources':{'core':{'limit':5000,'used':89,'remaining':4911,'reset':1767323045},"
                        + "'search':{'limit':30,'used':0,'remaining':30,'reset':1767323045}}}");
        GHRateLimit limit = gitHub.rateLimit().read();
        assertThat(limit.getCore().getRemaining(), is(4911));
        assertThat(limit.getCore().getResetAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(limit.getSearch().getLimit(), is(30));
        assertThat(limit.getGraphql(), nullValue());
    }

    /**
     * A checker that waits when no request is left must not stop the request that tells how many are left.
     */
    @Test
    public void rateLimitIsNotChecked() {
        List<RateLimitChecker.Record> checked = new ArrayList<>();
        GitHub checking = new GitHubBuilder().withConnector(request -> {
            String limit = "{\"limit\":60,\"used\":1,\"remaining\":59,\"reset\":4000000000}";
            return new Response(request,
                    200,
                    "{\"resources\":{\"core\":" + limit + ",\"search\":" + limit + ",\"graphql\":" + limit
                            + ",\"integration_manifest\":" + limit + "}}",
                    Map.of());
        }).withRateLimitChecker((limit, count) -> checked.add(limit) && false, RateLimitTarget.CORE).build();
        assertThat(checking.rateLimit().read().getCore().getRemaining(), is(59));
        assertThat(checked, empty());
        checking.meta().read();
        assertThat(checked, hasSize(1));
    }

    /** GitHub makes the report later. Until then there is nothing to read, and the function does not run. */
    @Test
    public void sbomReport() {
        answers.put("GET /repos/o/r/dependency-graph/sbom/generate-report", "{'sbom_url':'" + API + REPORT + "'}");
        statuses.put("GET " + REPORT, 202);
        GHSbomReport report = repository.sbomReports().create();
        assertThat(report, isAddressEqualTo(gitHub.repository("o/r").sbomReport("a-b")));
        assertThat(report.getUrl(), is(URI.create(API + REPORT)));
        assertThat(report.read().getResult(), is(Optional.empty()));
        assertThat(report.readRaw(in -> {
            throw new AssertionError("nothing to read");
        }).getResult(), is(Optional.empty()));

        answers.put("GET " + REPORT,
                "{'spdxVersion':'SPDX-2.3','SPDXID':'SPDXRef-DOCUMENT','creationInfo':{'creators':['Tool: x'],"
                        + "'created':'2026-01-02T03:04:05Z'},'packages':[{'SPDXID':'a','name':'app','filesAnalyzed':false,"
                        + "'externalRefs':[{'referenceCategory':'PACKAGE-MANAGER','referenceType':'purl',"
                        + "'referenceLocator':'pkg:maven/o/app@1'}]}],"
                        + "'relationships':[{'spdxElementId':'a','relatedSpdxElement':'b','relationshipType':'DEPENDS_ON'}]}");
        GHSbom sbom = report.read().await();
        assertThat(sbom.getSpdxVersion(), is("SPDX-2.3"));
        assertThat(sbom.getSpdxId(), is("SPDXRef-DOCUMENT"));
        assertThat(sbom.getCreatedAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        GHSbomPackage own = sbom.getPackages().get(0);
        assertThat(own.getSpdxId(), is("a"));
        assertThat(own.hasAnalyzedFiles(), is(false));
        assertThat(own.getExternalReferences().get(0).getLocator(), is("pkg:maven/o/app@1"));
        assertThat(sbom.getRelationships().get(0).getSourceId(), is("a"));
        assertThat(sbom.getRelationships().get(0).getTargetId(), is("b"));
        assertThat(report.readRaw(TEXT).await(), startsWith("{\"spdxVersion\":\"SPDX-2.3\""));
        assertThat("null would look like a report that is not ready",
                assertThrows(NullPointerException.class, () -> report.readRaw(in -> null)).getMessage(),
                is("The function returned null"));
        assertThrows(GHNotFoundException.class, () -> repository.sbomReport("old").readRaw(TEXT));
    }

    /**
     * The way from an app to a token: find the installation of an organization, a user or a repository, and create one.
     */
    @Test
    public void tokenOfAnInstallation() {
        answers.put("GET /orgs/o/installation", INSTALLATION);
        answers.put("GET /users/o/installation", INSTALLATION);
        answers.put("GET /repos/o/r/installation", INSTALLATION);
        answers.put("GET /app/installations/7", INSTALLATION);
        answers.put("POST /app/installations/7/access_tokens",
                "{'token':'ghs_1','expires_at':'2026-01-02T03:04:05Z','permissions':{'contents':'read'},"
                        + "'repository_selection':'selected','repositories':[{" + REPO + "}]}");

        GHInstallation installation = gitHub.organization("o").installation().read();
        assertThat(gitHub.user("o").installation().read(), is(installation));
        assertThat(repository.installation().read(), is(installation));
        assertThat(gitHub.user("o").installation(), not(gitHub.organization("o").installation()));
        assertThat(repository.installation().repository(), isAddressEqualTo(repository));
        assertThat(installation, isAddressEqualTo(gitHub.app().installation(7)));
        assertThat(installation.read().getPermissions(), is(Map.of("contents", "write")));
        requests.clear();

        GHInstallationToken token = installation.tokens()
                .create(t -> t.permission("contents", "read").permission("issues", "read").repositoryIds(1, 2));
        installation.tokens().create(t -> t.repositories("r"));
        installation.tokens().create();
        String address = "POST /app/installations/7/access_tokens";
        assertThat(requests,
                sent(address
                        + " {\"permissions\":{\"contents\":\"read\",\"issues\":\"read\"},\"repository_ids\":[1,2]}",
                        address + " {\"repositories\":[\"r\"]}",
                        address + " {}"));

        assertThat(token.getToken(), is("ghs_1"));
        assertThat(token.getExpiresAt(), is(Instant.parse("2026-01-02T03:04:05Z")));
        assertThat(token.getPermissions(), is(Map.of("contents", "read")));
        assertThat(token.getRepositories(), contains(isAddressEqualTo(gitHub.repository("o/r"))));
        assertThat(token.toString(), not(containsString("ghs_1")));
        assertThat(new InstallationTokenRecord("ghs_1", null, null, null, null).toString(),
                is("InstallationTokenRecord(secret)"));
    }

    /** The options compare by value, also for the lists of numbers. */
    @Test
    public void tokenOptionsCompare() {
        GHInstallationTokenCreateOptions options = new GHInstallationTokenCreateOptions().repositoryIds(1, 2);
        assertThat(options.matches(t -> t.repositoryIds(1, 2)), is(true));
        assertThat(options.matches(t -> t.repositoryIds(2)), is(false));
    }
}
