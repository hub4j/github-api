package org.kohsuke.github.v2;

import org.kohsuke.github.v2.internal.records.ActorsRecord;
import org.kohsuke.github.v2.internal.records.BranchProtectionRecord;
import org.kohsuke.github.v2.internal.records.ReviewProtectionRecord;
import org.kohsuke.github.v2.internal.records.StatusCheckProtectionRecord;

import java.util.List;
import java.util.function.Function;

/**
 * Turns the settings that GitHub sent into the ones to send. GitHub uses different names and forms for the two.
 */
final class GHBranchProtectionCopy {

    /** GitHub sends no app if any can report the check. It wants this number for that, or it chooses an app. */
    private static final long ANY_APP = -1;

    private static void copyActors(ActorsRecord from, GHActorOptions to) {
        to.users(names(from.users(), user -> user.login()));
        to.teams(names(from.teams(), team -> team.slug()));
        to.apps(names(from.apps(), app -> app.slug()));
    }

    private static void copyChecks(StatusCheckProtectionRecord from, GHStatusCheckProtectionOptions to) {
        to.strict(Boolean.TRUE.equals(from.strict()));
        if (from.checks() != null) {
            from.checks().forEach(check -> to.check(check.context(), check.appId() == null ? ANY_APP : check.appId()));
        }
    }

    private static void copyReviews(ReviewProtectionRecord from, GHReviewProtectionOptions to) {
        to.dismissStaleReviews(Boolean.TRUE.equals(from.dismissStaleReviews()));
        to.requireCodeOwnerReviews(Boolean.TRUE.equals(from.requireCodeOwnerReviews()));
        to.requireLastPushApproval(Boolean.TRUE.equals(from.requireLastPushApproval()));
        if (from.requiredApprovingReviewCount() != null) {
            to.requiredApprovals(from.requiredApprovingReviewCount());
        }
        if (from.dismissalRestrictions() != null) {
            to.dismissalRestrictions(actors -> copyActors(from.dismissalRestrictions(), actors));
        }
        if (from.bypassPullRequestAllowances() != null) {
            to.bypassAllowances(actors -> copyActors(from.bypassPullRequestAllowances(), actors));
        }
    }

    private static boolean isOn(BranchProtectionRecord.Switch setting) {
        return setting != null && Boolean.TRUE.equals(setting.enabled());
    }

    private static <T> String[] names(List<T> items, Function<T, String> name) {
        return items == null ? new String[0] : items.stream().map(name).toArray(String[]::new);
    }

    static GHBranchProtectionOptions of(BranchProtectionRecord from) {
        GHBranchProtectionOptions to = new GHBranchProtectionOptions().allowDeletions(isOn(from.allowDeletions()))
                .allowForcePushes(isOn(from.allowForcePushes()))
                .allowForkSyncing(isOn(from.allowForkSyncing()))
                .blockCreations(isOn(from.blockCreations()))
                .enforceAdmins(isOn(from.enforceAdmins()))
                .lockBranch(isOn(from.lockBranch()))
                .requiredConversationResolution(isOn(from.requiredConversationResolution()))
                .requiredLinearHistory(isOn(from.requiredLinearHistory()));
        if (from.requiredStatusChecks() != null) {
            to.requiredStatusChecks(checks -> copyChecks(from.requiredStatusChecks(), checks));
        }
        if (from.requiredPullRequestReviews() != null) {
            to.requiredReviews(reviews -> copyReviews(from.requiredPullRequestReviews(), reviews));
        }
        if (from.restrictions() != null) {
            to.restrictions(actors -> copyActors(from.restrictions(), actors));
        }
        return to;
    }

    private GHBranchProtectionCopy() {
    }
}
