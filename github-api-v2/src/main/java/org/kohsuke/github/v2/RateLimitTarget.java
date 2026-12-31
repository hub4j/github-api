package org.kohsuke.github.v2;

/**
 * A kind of request that GitHub counts apart from the others.
 *
 * @see GitHubBuilder#withRateLimitChecker(RateLimitChecker, RateLimitTarget)
 */
public enum RateLimitTarget {
    /** Every request without a limit of its own. */
    CORE,

    /** The requests that use GraphQL. GitHub counts points for them, not requests. */
    GRAPHQL,

    /** The request that creates an app from a manifest: see {@link GitHub#appManifest(String)}. */
    INTEGRATION_MANIFEST,

    /** The searches: see {@link GitHub#search()}. */
    SEARCH
}
