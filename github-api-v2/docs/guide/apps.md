# Apps, licenses and GitHub itself

## GitHub Apps

An app signs in with a JWT, finds an installation, and creates a token for it. The token needs a connection of its own:

```java
GitHub app = new GitHubBuilder().withAuthorizationProvider(new JWTTokenProvider("12345", Path.of("key.pem"))).build();
GHInstallation installation = app.organization("o").installation().read();         // or user("x"), or repository("o/r")
GHInstallationToken token = installation.tokens().create(t -> t.permission("contents", "read").repositories("r"));

GitHub asInstallation = new GitHubBuilder().withAppInstallationToken(token.getToken()).build();
for (GHRepositorySummary accessible : asInstallation.installation().repositories().items()) {
    System.out.println(accessible.getFullName());
}
```

- `JWTTokenProvider` is in `org.kohsuke.github.v2.authorization`. It reads a key in the PKCS#8 format, and its exception says how to convert one. Add
  `jjwt-api`, `jjwt-impl` and `jjwt-jackson` of `io.jsonwebtoken`, version 0.12 or later, to your build: the library does not bring them.
- A token works for one hour. For a program that runs longer, `AppInstallationAuthorizationProvider` creates a new one in time:
  `new GitHubBuilder().withAuthorizationProvider(new AppInstallationAuthorizationProvider(() -> installation.tokens().create()))`.
- `tokens().create()` without options gives the token everything that the installation can do.
- A webhook has the id of the installation, so `payload.getInstallation().tokens().create()` needs no read.
- `github.app()` is the app of the credentials. Only it has `installations()`, `installation(id)` and `installationRequests()`.
  `github.app("dependabot")` can only read, and needs no JWT.
- Permissions are a `Map<String, String>`, because GitHub adds some without notice.
- `github.appManifest(code).createApp()` returns the private key and the secrets of a new app. GitHub sends them once.
- `toString()` shows neither tokens nor keys. The JSON of an object has them. The connection writes answers to its log at the level `FINEST`, with tokens.

## Marketplace

```java
for (GHMarketplacePlan plan : github.marketplace().plans().items()) {
    for (GHMarketplaceAccount customer : plan.accounts().items()) {
        System.out.println(customer.getLogin() + " pays next at " + customer.getPurchase().getNextBillingDate());
    }
}
boolean pays = github.marketplace().account(4).readOptional().isPresent();         // the id of a user or an organization
```

`github.myself().marketplacePurchases()` has what the user bought. Neither 1.x nor 2.x has methods for the test data of GitHub, which is at
`marketplace_listing/stubbed`.

## Licenses

```java
String text = github.license("mit").read().getBody();
GHLicenseFile file = repo.license().read();
System.out.println(file.getPath() + " has " + file.getLicense().getSpdxId());
```

If GitHub does not know the license, its key is `other` and `read()` on it throws. `repo.license().readOptional()` is empty if the repository has no
license file.

## Markdown

```java
String html = github.markdown().render("**Hello**");
String comment = github.markdown().render("See #42", m -> m.mode(GHMarkdownOptions.Mode.GFM).context("o/r"));
```

1.x returned a `Reader`. 2.x returns the text.

## Dependencies

GitHub announced the end of the request behind `getSBOM()`. Now it makes a report in the background, usually within some seconds:

```java
GHSbomReport report = repo.sbomReports().create();
GHSbom sbom = report.read().await();
sbom.getPackages().forEach(p -> System.out.println(p.getName() + " " + p.getVersionInfo()));

Path spdx = Path.of("sbom.json");                    // or the text, for another tool
report.readRaw(in -> Files.copy(in, spdx, StandardCopyOption.REPLACE_EXISTING)).await();
```

The document has the SPDX format. We checked a report on 2026-12-27: it has version 2.3 and the same fields as the old answer.

## The server

```java
github.checkApiUrlValidity();                                                      // throws if this is no GitHub API
List<String> firewall = github.meta().read().getHooks();
int left = github.rateLimit().read().getCore().getRemaining();
```

- `github.rateLimit().readOptional()` is empty on a server without limits. 1.x returned invented numbers.
- `getResetAt()` is by the clock of GitHub. 1.x corrected it for a wrong clock on your side.
- To wait when few requests are left, set a `RateLimitChecker` on the `GitHubBuilder`. Its record has the time by the clock of your computer.

## From 1.x

| 1.x | 2.x |
|---|---|
| `github.getApp()`, `getApp(slug)` | `github.app().read()`, `github.app(slug).read()` |
| `app.getInstallationById(id)` | `github.app().installation(id).read()` |
| `app.getInstallationByOrganization(o)`, `ByUser(x)`, `ByRepository(o, r)` | `github.organization(o).installation().read()`, the same on `user` and `repository` |
| `app.listInstallations(since)` | `github.app().installations().query(q -> q.since(time))` |
| `installation.createToken(permissions).create()` | `installation.tokens().create(t -> t.permission(name, value))` |
| `installation.deleteInstallation()` | `installation.delete()` |
| `installation.getMarketplaceAccount()` | `github.marketplace().account(installation.getAccount().getId()).read()` |
| `github.getInstallation().listRepositories()` | `github.installation().repositories()` |
| `github.getMyself().getAppInstallations()` | `github.myself().installations()` |
| `github.createAppFromManifest(code)` | `github.appManifest(code).createApp()` |
| `github.listMarketplacePlans()`, `getMyMarketplacePurchases()` | `github.marketplace().plans()`, `github.myself().marketplacePurchases()` |
| `github.listLicenses()`, `getLicense(key)` | `github.licenses()`, `github.license(key).read()` |
| `license.getPermitted()`, `getRequired()`, `getForbidden()` | `getPermissions()`, `getConditions()`, `getLimitations()` |
| `repo.getLicenseContent()` | `repo.license().read()` |
| `github.renderMarkdown(text)`, `repo.renderMarkdown(text, mode)` | `github.markdown().render(text, options)` |
| `repo.getSBOM()` | `repo.sbomReports().create().read().await()` |
| `github.getMeta()`, `getRateLimit()` | `github.meta().read()`, `github.rateLimit().read()` |
