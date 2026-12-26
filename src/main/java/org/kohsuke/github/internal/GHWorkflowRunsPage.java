package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.GHWorkflowRun;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of workflow runs result when listing workflow runs.
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD", "EI_EXPOSE_REP" }, justification = "JSON API")
public class GHWorkflowRunsPage implements GitHubPage<GHWorkflowRun> {
    private int totalCount;
    private GHWorkflowRun[] workflowRuns;

    @Override
    public GHWorkflowRun[] getItems() {
        return workflowRuns;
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
