package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.GHCheckRun;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of check-runs result when listing check-runs.
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD", "EI_EXPOSE_REP" }, justification = "JSON API")
public class GHCheckRunsPage implements GitHubPage<GHCheckRun> {
    private GHCheckRun[] checkRuns;
    private int totalCount;

    @Override
    public GHCheckRun[] getItems() {
        return checkRuns;
    }

    /**
     * Gets the total count.
     *
     * @return the total count
     */
    public int getTotalCount() {
        return totalCount;
    }
}
