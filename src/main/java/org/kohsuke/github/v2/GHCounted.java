package org.kohsuke.github.v2;

/**
 * A list whose total GitHub tells. Lists without this interface never have a total, such as the issues of a repository.
 */
public interface GHCounted {

    /**
     * Reads how many items there are. Sends one request for the smallest page, whatever the number of items.
     *
     * @return the number of items when GitHub answered. For a search it can be more than the 1,000 that GitHub returns.
     */
    long readTotalCount();
}
