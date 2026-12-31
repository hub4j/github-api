package org.kohsuke.github;

import com.infradna.tool.bridge_method_injector.WithBridgeMethods;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

// TODO: Auto-generated Javadoc
/**
 * The response that is returned when updating repository content.
 */
public class GHContentUpdateResponse {

    /**
     * Create default GHContentUpdateResponse instance
     */
    public GHContentUpdateResponse() {
    }

    private GHContent content;
    private GitCommit commit;

    /**
     * Gets content.
     *
     * @return the content
     */
    @SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Expected behavior")
    public GHContent getContent() {
        return content;
    }

    /**
     * Gets commit.
     *
     * @return the commit
     */
    @WithBridgeMethods(value = GHCommit.class, adapterMethod = "gitCommitToGHCommit")
    public GitCommit getCommit() {
        return commit;
    }

    private Object gitCommitToGHCommit(GitCommit commit, Class targetType) {
        return new GHCommit(new GHCommit.ShortInfo(commit));
    }

}
