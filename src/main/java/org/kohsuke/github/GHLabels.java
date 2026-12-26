package org.kohsuke.github;

import java.util.function.Consumer;

/**
 * The labels of one repository. Getting this object sends no request.
 */
public class GHLabels {

    private final GHEndpoint endpoint;

    GHLabels(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a label. Sends one request.
     *
     * @param name
     *            the name
     * @return the new label
     */
    public GHLabelV2 create(String name) {
        return create(name, options -> {
        });
    }

    /**
     * Creates a label. Sends one request.
     *
     * @param name
     *            the name
     * @param options
     *            the optional values, as a lambda or as {@link GHLabelCreateOptions}
     * @return the new label
     */
    public GHLabelV2 create(String name, Consumer<GHLabelCreateOptions> options) {
        return endpoint.post(GHLabelV2.class,
                RequestValues.copyOf(GHOptions.fill(new GHLabelCreateOptions(), options)).put("name", name));
    }

    /**
     * Lists all labels. The first request goes out when you read the first item, and each page loads when you reach it.
     *
     * @return the labels
     */
    public PagedIterableV2<GHLabelV2> list() {
        return endpoint.list(GHLabelV2[].class, new RequestValues());
    }
}
