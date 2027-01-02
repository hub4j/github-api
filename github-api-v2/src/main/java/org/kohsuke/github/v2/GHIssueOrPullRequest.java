package org.kohsuke.github.v2;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import javax.annotation.CheckForNull;
import javax.annotation.CheckReturnValue;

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
    @CheckReturnValue
    GHIssueComments comments();

    /**
     * Gets the assigned users.
     *
     * @return the users, in a list that cannot change, or null if GitHub did not send it
     */
    @CheckForNull
    List<GHUserSummary> getAssignees();

    /**
     * Gets how the author relates to the repository. It is {@code UNKNOWN} for a value that this version does not know,
     * and {@link #getAuthorAssociationString()} has the text.
     *
     * @return the relation, or null if GitHub did not send it
     */
    @CheckForNull
    GHCommentAuthorAssociation getAuthorAssociation();

    /**
     * Gets the text that GitHub sent for {@link #getAuthorAssociation()}.
     *
     * @return the text, or null if GitHub did not send it
     */
    @CheckForNull
    String getAuthorAssociationString();

    /**
     * Gets the text, in Markdown.
     *
     * @return the text, or null if there is none
     */
    @CheckForNull
    String getBody();

    /**
     * Gets when it closed.
     *
     * @return the time, or null if it is open
     */
    @CheckForNull
    Instant getClosedAt();

    /**
     * Gets when the author opened it.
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
    List<GHLabel> getLabels();

    /**
     * Gets why someone locked the conversation, for example {@code off-topic}.
     *
     * @return the reason, or null if there is none
     */
    @CheckForNull
    String getLockReason();

    /**
     * Gets the milestone.
     *
     * @return the milestone, or null if it has none
     */
    @CheckForNull
    GHMilestone getMilestone();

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
     * Gets the state. It is {@code UNKNOWN} for a value that this version does not know, and {@link #getStateString()}
     * has the text.
     *
     * @return the state, or null if GitHub did not send it
     */
    @CheckForNull
    GHIssueState getState();

    /**
     * Gets the text that GitHub sent for {@link #getState()}.
     *
     * @return the text, or null if GitHub did not send it
     */
    @CheckForNull
    String getStateString();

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
     * @return the author, or null if the account no longer exists
     */
    @CheckForNull
    GHUserSummary getUser();

    /**
     * Tells whether only collaborators can comment.
     *
     * @return true if only collaborators can comment, or null if GitHub did not send it
     */
    @CheckForNull
    Boolean isLocked();

    /**
     * Gets the issue. For a pull request, this is the issue with the same number. Sends no request.
     *
     * @return the reference
     */
    @CheckReturnValue
    GHIssueReference issue();

    /**
     * Gets the labels, to list or change them. Sends no request.
     *
     * @return the labels
     */
    @CheckReturnValue
    GHIssueLabels labels();

    /**
     * Gets what happened, in order. Sends no request.
     *
     * @return the items
     */
    @CheckReturnValue
    GHTimeline timeline();
}
