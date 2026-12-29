package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.kohsuke.github.GHWorkflow;

// TODO: Auto-generated Javadoc
/**
 * Represents the one page of workflow result when listing workflows.
 */
@SuppressFBWarnings(value = { "UWF_UNWRITTEN_FIELD", "EI_EXPOSE_REP" }, justification = "JSON API")
public class GHWorkflowsPage implements GitHubPage<GHWorkflow> {
    private int totalCount;
    private GHWorkflow[] workflows;

    @Override
    public GHWorkflow[] getItems() {
        return workflows;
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
