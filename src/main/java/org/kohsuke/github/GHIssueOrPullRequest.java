package org.kohsuke.github;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import javax.annotation.CheckForNull;

/**
 * What issues and pull requests have in common. GitHub treats every pull request as an issue too. For changes that
 * apply to both, use {@link #issue()}.
 * <p>
 * Only this library implements this interface. Later versions can add methods to it.
 */
public interface GHIssueOrPullRequest extends GHSnapshot {

    /**
     * Gets the comments. Sends no request.
     *
     * @return the comments
     */
    GHIssueComments comments();

    /**
     * Gets the text, in Markdown.
     *
     * @return the text, or null if there is none
     */
    @CheckForNull
    String getBody();

    /**
     * Gets when it was closed.
     *
     * @return the time, or null if it is open
     */
    @CheckForNull
    Instant getClosedAt();

    /**
     * Gets when it was opened.
     *
     * @return the time, or null if GitHub did not send it
     */
    @CheckForNull
    Instant getCreatedAt();

    /**
     * Gets the address of the web page.
     *
     * @return the address, or null if GitHub did not send it
     */
    @CheckForNull
    URI getHtmlUrl();

    /**
     * Gets the id. This is not the number, and an issue and its pull request have different ids.
     *
     * @return the id, or null if GitHub did not send it
     */
    @CheckForNull
    Long getId();

    /**
     * Gets the labels.
     *
     * @return the labels, in a list that cannot change, or null if GitHub did not send it
     */
    @CheckForNull
    List<GHLabelV2> getLabels();

    /**
     * Gets the id that GraphQL uses.
     *
     * @return the id, or null if GitHub did not send it
     */
    @CheckForNull
    String getNodeId();

    /**
     * Gets the number.
     *
     * @return the number, or null if GitHub did not send it
     */
    @CheckForNull
    Integer getNumber();

    /**
     * Gets the state.
     *
     * @return the state, or null if GitHub did not send it
     */
    @CheckForNull
    GHIssueStateV2 getState();

    /**
     * Gets the title.
     *
     * @return the title, or null if GitHub did not send it
     */
    @CheckForNull
    String getTitle();

    /**
     * Gets when it last changed.
     *
     * @return the time, or null if GitHub did not send it
     */
    @CheckForNull
    Instant getUpdatedAt();

    /**
     * Gets the author.
     *
     * @return the author, or null if the account was deleted
     */
    @CheckForNull
    GHUserSummary getUser();

    /**
     * Gets the issue. For a pull request, this is the issue with the same number. Sends no request.
     *
     * @return the reference
     */
    GHIssueReference issue();

    /**
     * Gets the labels, to list or change them. Sends no request.
     *
     * @return the labels
     */
    GHIssueLabels labels();
}
