package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.GHWorkflowJob;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of jobs result when listing jobs from a workflow run.
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD", "EI_EXPOSE_REP" }, justification = "JSON API")
public class GHWorkflowJobsPage implements GitHubPage<GHWorkflowJob> {
    private GHWorkflowJob[] jobs;
    private int totalCount;

    @Override
    public GHWorkflowJob[] getItems() {
        return jobs;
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
