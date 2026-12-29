package org.kohsuke.github.v2;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Equality: objects with the same record are equal, references are equal only to themselves, and {@code sameAddress}
 * compares addresses.
 */
public class V2EqualityTest extends V2TestBase {

    private static final String COMMIT = "'sha':'abc','url':'" + API + "/repos/o/r/commits/abc',"
            + "'html_url':'https://github.com/o/r/commit/abc','author':null,'committer':" + BOT
            + ",'parents':[],'commit':{'message':'Fix it',"
            + "'author':{'name':'A','email':'a@example.com','date':'2026-01-02T03:04:05Z'},"
            + "'committer':{'name':'C','email':'c@example.com','date':'2026-02-02T03:04:05Z'}}";

    private static String labelWith(String color) {
        return LABEL.replace("ff0000", color);
    }

    /** A record that changed is a different object. */
    @Test
    public void changedRecordIsNotEqual() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        answers.put("PATCH /repos/o/r/labels/kind/bug", labelWith("00ff00"));
        GHLabel before = repository.label("kind/bug").read();
        GHLabel after = before.update(u -> u.color("00ff00"));

        assertThat(after, not(equalTo(before)));
        assertThat(after.getColor(), is("00ff00"));
    }

    /** Two reads of the same record are equal and have the same hash code. */
    @Test
    public void equalRecordsAreEqualWithTheSameHashCode() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        GHLabel first = repository.label("kind/bug").read();
        GHLabel second = repository.label("kind/bug").read();

        assertThat(first, equalTo(second));
        assertThat(first.hashCode(), is(second.hashCode()));
        assertThat(first, equalTo(first));
    }

    /** A reference is not equal to the object read from it, but both have the same address. */
    @Test
    public void referenceIsNotEqualToTheObjectReadFromIt() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        GHLabelReference reference = repository.label("kind/bug");
        GHLabel label = reference.read();

        assertThat(reference, not(equalTo(label)));
        assertThat(label, not(equalTo(reference)));
        assertThat(reference.sameAddress(label), is(true));
        assertThat(label.sameAddress(reference), is(true));
    }

    /** Different addresses are not the same, including a different server. */
    @Test
    public void sameAddressIsFalseForOtherAddresses() {
        GHLabelReference bug = repository.label("kind/bug");

        assertThat(bug.sameAddress(repository.label("kind/feature")), is(false));
        assertThat(bug.sameAddress(gitHub.repository("fork/r").label("kind/bug")), is(false));
        assertThat(bug.sameAddress(null), is(false));
    }

    /** A set of references keeps both, and only sameAddress removes the duplicates of an address. */
    @Test
    public void setOfReferencesDeduplicatesOnlyThroughSameAddress() {
        Set<GHLabelReference> references = new HashSet<>();
        references.add(repository.label("kind/bug"));
        references.add(repository.label("kind/bug"));

        assertThat(references, hasSize(2));

        List<GHLabelReference> distinct = new ArrayList<>();
        for (GHLabelReference reference : references) {
            if (distinct.stream().noneMatch(kept -> kept.sameAddress(reference))) {
                distinct.add(reference);
            }
        }
        assertThat(distinct, hasSize(1));
    }

    /** A set of snapshots keeps one object for each content. */
    @Test
    public void setOfSnapshotsDeduplicatesEqualContent() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        Set<GHLabel> labels = new HashSet<>();
        labels.add(repository.label("kind/bug").read());
        labels.add(repository.label("kind/bug").read());

        assertThat(labels, hasSize(1));

        answers.put("GET /repos/o/r/labels/kind/bug", labelWith("00ff00"));
        labels.add(repository.label("kind/bug").read());

        assertThat(labels, hasSize(2));
    }

    /** A summary and a full object with the same fields are never equal, because their records have other types. */
    @Test
    public void summaryAndFullObjectAreNotEqual() {
        answers.put("GET /repos/o/r/commits", "[{" + COMMIT + "}]");
        answers.put("GET /repos/o/r/commits/abc", "{" + COMMIT + "}");
        GHCommitSummary summary = repository.commits().items().toList().get(0);
        GHCommit full = repository.commit("abc").read();

        assertThat(full, not(equalTo(summary)));
        assertThat(summary, not(equalTo(full)));
        assertThat(full.sameAddress(summary), is(true));
    }

    /** Two references to one address are not equal, but they have the same address. */
    @Test
    public void twoReferencesToOneAddressAreNotEqual() {
        GHLabelReference first = repository.label("kind/bug");
        GHLabelReference second = repository.label("kind/bug");

        assertThat(first, not(equalTo(second)));
        assertThat(first, equalTo(first));
        assertThat(first.sameAddress(second), is(true));
    }
}
