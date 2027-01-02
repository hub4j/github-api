package org.kohsuke.github.v2;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads the bytes that GitHub sends. The library opens and closes the stream.
 *
 * @param <R>
 *            the type of what the function returns
 */
@FunctionalInterface
public interface InputStreamFunction<R> {

    /**
     * Reads the stream.
     *
     * @param stream
     *            the bytes
     * @return the result
     * @throws IOException
     *             if reading fails. The caller of the library gets a {@link GHException} with this cause.
     */
    R apply(InputStream stream) throws IOException;
}
