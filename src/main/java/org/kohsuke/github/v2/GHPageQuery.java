package org.kohsuke.github.v2;

/**
 * The page size, for lists that GitHub cannot filter.
 */
public final class GHPageQuery extends GHQuery<GHPageQuery> {

    /**
     * Creates a query with nothing set.
     */
    public GHPageQuery() {
    }

    @Override
    GHPageQuery newInstance() {
        return new GHPageQuery();
    }
}
