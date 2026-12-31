package org.kohsuke.github.v2.authorization;

import java.io.IOException;

import javax.annotation.CheckForNull;

/**
 * Supplies the credentials for requests. The client asks before each request, so a provider can replace credentials
 * that expire. Threads can share a client, so a provider that changes has to be thread-safe.
 *
 * @author Liam Newman
 */
@FunctionalInterface
public interface AuthorizationProvider {
    /**
     * Sends requests without credentials.
     */
    AuthorizationProvider ANONYMOUS = () -> null;

    /**
     * Gets the value of the {@code Authorization} header, for example {@code Bearer myToken}.
     *
     * @return the value, or null to send the request without credentials
     * @throws IOException
     *             if the credentials are not available
     */
    @CheckForNull
    String getEncodedAuthorization() throws IOException;
}
