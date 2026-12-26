package org.kohsuke.github;

/**
 * The enum GHIssueStateReason.
 */
public enum GHIssueStateReason {

    /** Completed **/
    COMPLETED,

    /** Closed because another issue covers it. */
    DUPLICATE,

    /** Closed as not planned **/
    NOT_PLANNED,

    /** Re-opened **/
    REOPENED,

    /** Uknown **/
    UNKNOWN
}
