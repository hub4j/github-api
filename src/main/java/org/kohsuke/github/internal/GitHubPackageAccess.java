package org.kohsuke.github.internal;

import org.kohsuke.github.GHFileNotFoundException;
import org.kohsuke.github.GHIOException;
import org.kohsuke.github.GHRateLimit;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubAbuseLimitHandler;
import org.kohsuke.github.GitHubRateLimitHandler;
import org.kohsuke.github.GitHubRequest;
import org.kohsuke.github.PagedIterable;
import org.kohsuke.github.RateLimitChecker;
import org.kohsuke.github.RateLimitTarget;
import org.kohsuke.github.connector.GitHubConnectorResponse;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

/**
 * Gives the internal request and paging classes the few members of public classes that are not part of the public API.
 *
 * {@link GitHub} supplies the implementation when it creates a {@link GitHubClient}. Making these members public
 * instead would turn them into supported API.
 */
public interface GitHubPackageAccess {

    /**
     * Calls {@link RateLimitChecker#checkRateLimit(GHRateLimit.Record, long)}.
     *
     * @param checker
     *            the checker to call
     * @param rateLimitRecord
     *            the current rate limit
     * @param count
     *            the number of times the checker has been called for the current request
     * @return true if the checker waited and must be called again
     * @throws InterruptedException
     *             if the checker is interrupted while it waits
     */
    boolean checkRateLimit(@Nonnull RateLimitChecker checker, @Nonnull GHRateLimit.Record rateLimitRecord, long count)
            throws InterruptedException;

    /**
     * Creates a request.
     *
     * @param args
     *            the arguments, in order
     * @param headers
     *            the headers
     * @param injectedMappingValues
     *            the values to inject when reading the response
     * @param apiUrl
     *            the base API URL
     * @param urlPath
     *            the encoded path, or a full URL
     * @param method
     *            the HTTP method
     * @param rateLimitTarget
     *            the rate limit the request counts against
     * @param body
     *            the body, if any
     * @param forceBody
     *            whether to send arguments in the body for every method
     * @return the request
     */
    @Nonnull
    GitHubRequest createRequest(@Nonnull List<Map.Entry<String, Object>> args,
            @Nonnull Map<String, List<String>> headers,
            @Nonnull Map<String, Object> injectedMappingValues,
            @Nonnull String apiUrl,
            @Nonnull String urlPath,
            @Nonnull String method,
            @Nonnull RateLimitTarget rateLimitTarget,
            @CheckForNull byte[] body,
            boolean forceBody);

    /**
     * Gets the arguments of a request.
     *
     * @param request
     *            the request
     * @return the arguments, in order
     */
    @Nonnull
    List<Map.Entry<String, Object>> getArgs(@Nonnull GitHubRequest request);

    /**
     * Gets the rate limit to use before any response reports one.
     *
     * @return the default rate limit
     */
    @Nonnull
    GHRateLimit getDefaultRateLimit();

    /**
     * Gets the record for one target.
     *
     * @param rateLimit
     *            the rate limit
     * @param rateLimitTarget
     *            the target
     * @return the record
     */
    @Nonnull
    GHRateLimit.Record getRecord(@Nonnull GHRateLimit rateLimit, @Nonnull RateLimitTarget rateLimitTarget);

    /**
     * Gets a rate limit for a server that does not report one.
     *
     * @param rateLimitTarget
     *            the target
     * @return the rate limit
     */
    @Nonnull
    GHRateLimit getUnknownRateLimit(@Nonnull RateLimitTarget rateLimitTarget);

    /**
     * Reports whether a response is an error for the given handler.
     *
     * @param handler
     *            the handler
     * @param connectorResponse
     *            the response
     * @return true if the handler must handle the response
     * @throws IOException
     *             if the response cannot be read
     */
    boolean isError(@Nonnull GitHubAbuseLimitHandler handler, @Nonnull GitHubConnectorResponse connectorResponse)
            throws IOException;

    /**
     * Reports whether a response has status 400 or greater. The client calls this after the checks for rate and abuse
     * limits.
     *
     * @param connectorResponse
     *            the response
     * @return true if the response is an error
     * @throws IOException
     *             if the response cannot be read
     */
    boolean isError(@Nonnull GitHubConnectorResponse connectorResponse) throws IOException;

    /**
     * Reports whether a response is an error for the given handler.
     *
     * @param handler
     *            the handler
     * @param connectorResponse
     *            the response
     * @return true if the handler must handle the response
     * @throws IOException
     *             if the response cannot be read
     */
    boolean isError(@Nonnull GitHubRateLimitHandler handler, @Nonnull GitHubConnectorResponse connectorResponse)
            throws IOException;

    /**
     * Merges a newly observed rate limit into the current one.
     *
     * @param current
     *            the current rate limit
     * @param observed
     *            the observed rate limit
     * @return the merged rate limit
     */
    @Nonnull
    GHRateLimit mergeRateLimit(@Nonnull GHRateLimit current, @Nonnull GHRateLimit observed);

    /**
     * Throws the exception for a response with an error status.
     *
     * @param connectorResponse
     *            the response
     * @throws IOException
     *             always
     */
    void onError(@Nonnull GitHubConnectorResponse connectorResponse) throws IOException;

    /**
     * Creates a rate limit from the values in response headers.
     *
     * @param limit
     *            the limit
     * @param remaining
     *            the remaining requests
     * @param resetEpochSeconds
     *            the time the limit resets
     * @param connectorResponse
     *            the response
     * @param rateLimitTarget
     *            the target the values apply to
     * @return the rate limit
     */
    @Nonnull
    GHRateLimit readRateLimit(int limit,
            int remaining,
            long resetEpochSeconds,
            @Nonnull GitHubConnectorResponse connectorResponse,
            @Nonnull RateLimitTarget rateLimitTarget);

    /**
     * Creates a builder with the same values as a request.
     *
     * @param request
     *            the request
     * @return the builder
     */
    @Nonnull
    GitHubRequestBuilder<?> toBuilder(@Nonnull GitHubRequest request);

    /**
     * Creates the public iterable for an endpoint.
     *
     * @param <P>
     *            the page type
     * @param <T>
     *            the item type
     * @param endpoint
     *            the endpoint
     * @return the iterable
     */
    @Nonnull
    <P extends GitHubPage<T>, T> PagedIterable<T> toIterable(@Nonnull PaginatedEndpoint<P, T> endpoint);

    /**
     * Records response headers on an exception.
     *
     * @param e
     *            the exception
     * @param headers
     *            the response headers
     * @return the exception
     */
    @Nonnull
    GHFileNotFoundException withResponseHeaders(@Nonnull GHFileNotFoundException e,
            @Nonnull Map<String, List<String>> headers);

    /**
     * Records response headers on an exception.
     *
     * @param e
     *            the exception
     * @param headers
     *            the response headers
     * @return the exception
     */
    @Nonnull
    GHIOException withResponseHeaders(@Nonnull GHIOException e, @Nonnull Map<String, List<String>> headers);
}
