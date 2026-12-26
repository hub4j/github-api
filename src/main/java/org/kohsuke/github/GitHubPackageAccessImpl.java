package org.kohsuke.github;

import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.internal.GitHubPackageAccess;
import org.kohsuke.github.internal.GitHubPage;
import org.kohsuke.github.internal.GitHubRequestBuilder;
import org.kohsuke.github.internal.PaginatedEndpoint;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Implements {@link GitHubPackageAccess}. Each method only forwards to a package-private or protected member.
 */
final class GitHubPackageAccessImpl implements GitHubPackageAccess {

    /** The only instance. */
    static final GitHubPackageAccess INSTANCE = new GitHubPackageAccessImpl();

    private GitHubPackageAccessImpl() {
    }

    @Override
    public boolean checkRateLimit(RateLimitChecker checker, GHRateLimit.Record rateLimitRecord, long count)
            throws InterruptedException {
        return checker.checkRateLimit(rateLimitRecord, count);
    }

    @Override
    public GitHubRequest createRequest(List<Map.Entry<String, Object>> args,
            Map<String, List<String>> headers,
            Map<String, Object> injectedMappingValues,
            String apiUrl,
            String urlPath,
            String method,
            RateLimitTarget rateLimitTarget,
            byte[] body,
            boolean forceBody) {
        return new GitHubRequest(args,
                headers,
                injectedMappingValues,
                apiUrl,
                urlPath,
                method,
                rateLimitTarget,
                body,
                forceBody);
    }

    @Override
    public List<Map.Entry<String, Object>> getArgs(GitHubRequest request) {
        return request.argEntries();
    }

    @Override
    public GHRateLimit getDefaultRateLimit() {
        return GHRateLimit.DEFAULT;
    }

    @Override
    public GHRateLimit.Record getRecord(GHRateLimit rateLimit, RateLimitTarget rateLimitTarget) {
        return rateLimit.getRecord(rateLimitTarget);
    }

    @Override
    public GHRateLimit getUnknownRateLimit(RateLimitTarget rateLimitTarget) {
        return GHRateLimit.fromRecord(GHRateLimit.UnknownLimitRecord.current(), rateLimitTarget);
    }

    @Override
    public boolean isError(GitHubAbuseLimitHandler handler, GitHubConnectorResponse connectorResponse)
            throws IOException {
        return handler.isError(connectorResponse);
    }

    @Override
    public boolean isError(GitHubConnectorResponse connectorResponse) throws IOException {
        return GitHubConnectorResponseErrorHandler.STATUS_HTTP_BAD_REQUEST_OR_GREATER.isError(connectorResponse);
    }

    @Override
    public boolean isError(GitHubRateLimitHandler handler, GitHubConnectorResponse connectorResponse)
            throws IOException {
        return handler.isError(connectorResponse);
    }

    @Override
    public GHRateLimit mergeRateLimit(GHRateLimit current, GHRateLimit observed) {
        return current.getMergedRateLimit(observed);
    }

    @Override
    public void onError(GitHubConnectorResponse connectorResponse) throws IOException {
        GitHubConnectorResponseErrorHandler.STATUS_HTTP_BAD_REQUEST_OR_GREATER.onError(connectorResponse);
    }

    @Override
    public GHRateLimit readRateLimit(int limit,
            int remaining,
            long resetEpochSeconds,
            GitHubConnectorResponse connectorResponse,
            RateLimitTarget rateLimitTarget) {
        return GHRateLimit.fromRecord(new GHRateLimit.Record(limit, remaining, resetEpochSeconds, connectorResponse),
                rateLimitTarget);
    }

    @Override
    public GitHubRequestBuilder<?> toBuilder(GitHubRequest request) {
        return request.toBuilder();
    }

    @Override
    public <P extends GitHubPage<T>, T> PagedIterable<T> toIterable(PaginatedEndpoint<P, T> endpoint) {
        return new PagedIterable<>(endpoint);
    }

    @Override
    public GHFileNotFoundException withResponseHeaders(GHFileNotFoundException e, Map<String, List<String>> headers) {
        return e.withResponseHeaderFields(headers);
    }

    @Override
    public GHIOException withResponseHeaders(GHIOException e, Map<String, List<String>> headers) {
        return e.withResponseHeaderFields(headers);
    }
}
