/**
 * Internal classes of this library. <strong>Applications should not use them.</strong>
 * <p>
 * The classes are public so that the packages of this library can share them. They carry no compatibility promise: any
 * release can change, move or remove them. If the public API lacks something you need, please open an issue.
 *
 * <h2>How a request works</h2>
 * <ol>
 * <li>{@link org.kohsuke.github.GitHub} creates one {@link org.kohsuke.github.internal.GitHubClient}. The client owns
 * the connector, the credentials and the rate limit state, and many threads can share it.</li>
 * <li>A method such as {@link org.kohsuke.github.GitHub#getMeta()} creates a
 * {@link org.kohsuke.github.internal.Requester}. This is a {@link org.kohsuke.github.internal.GitHubRequestBuilder}
 * that also knows the client.</li>
 * <li>The method sets the path, the arguments and the HTTP method, then calls one of the {@code fetch} methods or
 * {@code send()}. The builder creates an immutable {@link org.kohsuke.github.GitHubRequest}.</li>
 * <li>The client adds the credentials and the default headers. It then runs the
 * {@link org.kohsuke.github.internal.GitHubRateLimitChecker} and passes the request to the
 * {@link org.kohsuke.github.connector.GitHubConnector}.</li>
 * <li>The client handles redirects, expired tokens and rate limits, and sends the request again if needed. It turns an
 * error status into an exception.</li>
 * <li>{@link org.kohsuke.github.internal.GitHubResponse} parses the body into the requested type. It injects the
 * {@link org.kohsuke.github.GitHub} instance, so that the new object can send requests of its own.</li>
 * </ol>
 *
 * <h2>How paging works</h2>
 * <p>
 * {@link org.kohsuke.github.internal.Requester#toIterable(Class, java.util.function.Consumer)} returns a
 * {@link org.kohsuke.github.PagedIterable} backed by a {@link org.kohsuke.github.internal.PaginatedEndpoint}. No
 * request is sent until the caller asks for the first item. {@link org.kohsuke.github.internal.PaginatedEndpointPages}
 * follows the {@code Link} header from page to page, and {@link org.kohsuke.github.internal.PaginatedEndpointItems}
 * walks the items on each page.
 * <p>
 * Some endpoints return a JSON object that holds the array. Each of those needs a
 * {@link org.kohsuke.github.internal.GitHubPage} class, such as {@link org.kohsuke.github.internal.GHWorkflowsPage}.
 *
 * <h2>Access to the main package</h2>
 * <p>
 * Java has no access level for "this library only". Two classes bridge the gap:
 * <ul>
 * <li>{@link org.kohsuke.github.internal.GitHubPackageAccess} lets this package call members that are hidden in
 * {@code org.kohsuke.github}. The main package implements it, and {@link org.kohsuke.github.GitHub} passes it to the
 * client.</li>
 * <li>{@link org.kohsuke.github.internal.Requester#of(org.kohsuke.github.GitHub)} lets other packages of this library
 * create a request:
 *
 * <pre>
 * GHMeta meta = Requester.of(gitHub).withUrlPath("/meta").fetch(GHMeta.class);
 * </pre>
 *
 * </li>
 * </ul>
 */
package org.kohsuke.github.internal;
