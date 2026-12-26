package org.kohsuke.github;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * The address of a label. A reference holds only an address. Getting one sends no request, so it does not show that the
 * object exists.
 */
public class GHLabelReference extends GHReference {

    GHLabelReference(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Deletes the label. Sends one request.
     */
    public void delete() {
        endpoint().delete();
    }

    /**
     * Reads the label as it is now, with all its fields. Sends one request.
     *
     * @return the label
     * @throws GHNotFoundException
     *             if it does not exist or the credentials do not allow access
     */
    public GHLabelV2 read() {
        return endpoint().read(GHLabelV2.class);
    }

    /**
     * Reads the label if it exists. Sends one request. Any other error still throws.
     * <p>
     * GitHub gives the same answer when the label is missing, when its parent is missing, and when the credentials do
     * not allow access.
     *
     * @return the label, or empty if it is not found or not visible
     */
    public Optional<GHLabelV2> readOptional() {
        return endpoint().readOptional(GHLabelV2.class);
    }

    /**
     * Changes the label. Sends one request, whatever the number of values.
     *
     * @param options
     *            the values to change, as a lambda or as {@link GHLabelUpdateOptions}
     * @return the label after the change. This instance stays as it is.
     */
    public GHLabelV2 update(Consumer<GHLabelUpdateOptions> options) {
        return endpoint().patch(GHLabelV2.class, GHOptions.fill(new GHLabelUpdateOptions(), options));
    }
}
