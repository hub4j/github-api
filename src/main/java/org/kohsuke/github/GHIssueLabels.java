package org.kohsuke.github;

import java.util.List;

/**
 * The labels on one issue or pull request. {@code add} and {@code remove} change which labels it has. To create a
 * label, use {@link GHRepositoryReference#labels()}. Getting this object sends no request.
 */
public class GHIssueLabels {

    private final GHEndpoint endpoint;

    GHIssueLabels(GHEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Adds labels and keeps the ones already there. GitHub creates labels that do not exist. Sends one request.
     *
     * @param names
     *            the names
     * @return all labels after the change
     */
    public List<GHLabelV2> add(String... names) {
        return List.of(endpoint.post(GHLabelV2[].class, new RequestValues().put("labels", List.of(names))));
    }

    /**
     * Lists all labels. The first request goes out when you read the first item, and each page loads when you reach it.
     *
     * @return the labels
     */
    public PagedIterableV2<GHLabelV2> list() {
        return endpoint.list(GHLabelV2[].class, new RequestValues());
    }

    /**
     * Removes one label. Sends one request.
     *
     * @param name
     *            the name
     * @return all labels after the change
     * @throws GHNotFoundException
     *             if it does not have the label
     */
    public List<GHLabelV2> remove(String name) {
        return List.of(endpoint.child(name).delete(GHLabelV2[].class));
    }
}
