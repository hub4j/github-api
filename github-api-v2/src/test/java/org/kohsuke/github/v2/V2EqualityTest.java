package org.kohsuke.github.v2;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Equality: {@code equals} needs the same address and the same data, {@code isAddressEqual} compares addresses, and
 * {@code correspondsTo} compares the fields that both objects have.
 */
public class V2EqualityTest extends V2TestBase {

    private static final String COMMIT = "'sha':'abc','url':'" + API + "/repos/o/r/commits/abc',"
            + "'html_url':'https://github.com/o/r/commit/abc','author':null,'committer':" + BOT
            + ",'parents':[],'commit':{'message':'Fix it',"
            + "'author':{'name':'A','email':'a@example.com','date':'2026-01-02T03:04:05Z'},"
            + "'committer':{'name':'C','email':'c@example.com','date':'2026-02-02T03:04:05Z'}}";

    /** An issue of the repository, with the fields that are given, and no title when it is null. */
    private static String issue(int number, long id, String title, String extra) {
        return "{'id':" + id + ",'number':" + number + ",'url':'" + API + "/repos/o/r/issues/" + number
                + "','html_url':'https://github.com/o/r/issues/" + number + "','state':'open'"
                + (title == null ? "" : ",'title':'" + title + "'") + extra + "}";
    }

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
        assertThat(after.correspondsTo(before), is(false));
        assertThat(after.getColor(), is("00ff00"));
    }

    /** A changed title is a difference, because both objects have a title. */
    @Test
    public void changedTitleDoesNotCorrespond() {
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ""));
        GHIssue before = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Fixed", ""));
        GHIssue after = repository.issue(5).read();

        assertThat(after.correspondsTo(before), is(false));
        assertThat(after, not(equalTo(before)));
    }

    /** Two objects at different addresses do not correspond, even if every other field matches. */
    @Test
    public void differentAddressDoesNotCorrespond() {
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ""));
        answers.put("GET /repos/o/r/issues/6", issue(6, 50, "Broken", ""));
        GHIssue five = repository.issue(5).read();
        GHIssue six = repository.issue(6).read();

        assertThat(five.isAddressEqual(six), is(false));
        assertThat(five.correspondsTo(six), is(false));
        assertThat(five, not(equalTo(six)));
    }

    /** Two issues at one address with different ids do not correspond, because both have an id. */
    @Test
    public void differentIdsDoNotCorrespond() {
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ""));
        GHIssue first = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues/5", issue(5, 51, "Broken", ""));
        GHIssue second = repository.issue(5).read();

        assertThat(first.isAddressEqual(second), is(true));
        assertThat(first.correspondsTo(second), is(false));
        assertThat(first, not(equalTo(second)));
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

    /** What Git stores and what GitHub shows of one commit have an address and people of different kinds. */
    @Test
    public void gitCommitCorrespondsToTheCommitReadFromIt() {
        answers.put("POST /repos/o/r/git/commits",
                "{'sha':'abc','url':'" + API + "/repos/o/r/git/commits/abc','message':'Fix it','tree':{'sha':'t'},"
                        + "'author':{'name':'A','email':'a@example.com','date':'2026-01-02T03:04:05Z'},"
                        + "'parents':[{'sha':'p'}]}");
        answers.put("GET /repos/o/r/commits/abc",
                "{" + COMMIT.replace("'author':null", "'author':" + BOT)
                        .replace("'parents':[]", "'parents':[{'sha':'p'}]") + "}");
        GHGitCommit stored = repository.commits().create("Fix it", "t", c -> c.parents("p"));
        GHCommit shown = stored.read();

        assertThat(stored.isAddressEqual(shown), is(true));
        assertThat(stored.correspondsTo(shown), is(true));
        assertThat(shown.correspondsTo(stored), is(true));
    }

    /** Hash codes of equal objects are equal, for references and for snapshots. */
    @Test
    public void hashCodeAgreesWithEquals() {
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ""));
        GHIssue first = repository.issue(5).read();
        GHIssue second = repository.issue(5).read();

        assertThat(first, equalTo(second));
        assertThat(first.hashCode(), is(second.hashCode()));
        assertThat(repository.issue(5).hashCode(), is(repository.issue(5).hashCode()));
    }

    /** Different addresses are not the same. */
    @Test
    public void isAddressEqualIsFalseForOtherAddresses() {
        GHLabelReference bug = repository.label("kind/bug");

        assertThat(bug.isAddressEqual(repository.label("kind/feature")), is(false));
        assertThat(bug.isAddressEqual(gitHub.repository("fork/r").label("kind/bug")), is(false));
        assertThat(bug.isAddressEqual(null), is(false));
    }

    /** GitHub ignores case in logins, wherever they are in the address. Names of files keep their case. */
    @Test
    public void loginsIgnoreCase() {
        GHOrganizationReference organization = gitHub.organization("o");

        assertThat(repository.collaborator("OctoCat"), isAddressEqualTo(repository.collaborator("octocat")));
        assertThat(repository.assignee("OctoCat"), isAddressEqualTo(repository.assignee("octocat")));
        assertThat(organization.member("OctoCat"), isAddressEqualTo(organization.member("octocat")));
        assertThat(organization.membership("OctoCat"), isAddressEqualTo(organization.membership("octocat")));
        assertThat(organization.publicMember("OctoCat"), isAddressEqualTo(organization.publicMember("octocat")));
        assertThat(organization.team("t").membership("OctoCat"),
                isAddressEqualTo(organization.team("t").membership("octocat")));
        assertThat(repository.file("collaborators/A"), not(isAddressEqualTo(repository.file("collaborators/a"))));
        assertThat(repository.label("A"), not(isAddressEqualTo(repository.label("a"))));
    }

    /** A field that is null on one side is missing there, and empty lists count as missing in correspondsTo only. */
    @Test
    public void missingFieldsDoNotCountAsDifferent() {
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ",'labels':[" + LABEL + "]"));
        GHIssue full = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues", "[" + issue(5, 50, null, ",'labels':[]") + "]");
        GHIssue summary = repository.issues().items().toList().get(0);

        assertThat(summary.getTitle(), nullValue());
        assertThat(summary.correspondsTo(full), is(true));
        assertThat(full.correspondsTo(summary), is(true));
        assertThat(summary, not(equalTo(full)));
    }

    /** A field that only one side has does not count, also inside objects and lists. */
    @Test
    public void missingNestedFieldsDoNotCountAsDifferent() {
        String plain = LABEL.replace("'description':null", "'description':'A bug'");
        answers.put("GET /repos/o/r/issues/5",
                issue(5, 50, "Broken", ",'user':{'id':1,'login':'a'},'labels':[" + LABEL + "]"));
        GHIssue some = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues/5",
                issue(5, 50, "Broken", ",'user':{'id':1,'login':'a','type':'User'},'labels':[" + plain + "]"));
        GHIssue more = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues/5",
                issue(5, 50, "Broken", ",'user':{'id':2,'login':'a'},'labels':[" + LABEL + "]"));
        GHIssue otherUser = repository.issue(5).read();
        answers.put("GET /repos/o/r/issues/5",
                issue(5, 50, "Broken", ",'user':{'id':1,'login':'a'},'labels':[" + LABEL + "," + LABEL + "]"));
        GHIssue moreLabels = repository.issue(5).read();

        assertThat(some.correspondsTo(more), is(true));
        assertThat(more.correspondsTo(some), is(true));
        assertThat(some.correspondsTo(otherUser), is(false));
        assertThat(some.correspondsTo(moreLabels), is(false));
        assertThat(moreLabels.correspondsTo(some), is(false));
    }

    /** An object without an address is still itself. */
    @Test
    public void objectWithoutAddressCorrespondsToItself() {
        answers.put("GET /user/emails", "[{'email':'a@example.com','primary':true,'verified':true}]");
        List<GHEmail> first = gitHub.myself().emails().items().toList();
        List<GHEmail> second = gitHub.myself().emails().items().toList();

        assertThat(first.get(0).correspondsTo(first.get(0)), is(true));
        assertThat(first.get(0).correspondsTo(second.get(0)), is(false));
    }

    /** A reference is not equal to the object read from it, but both have the same address. */
    @Test
    public void referenceIsNotEqualToTheObjectReadFromIt() {
        answers.put("GET /repos/o/r/labels/kind/bug", LABEL);
        GHLabelReference reference = repository.label("kind/bug");
        GHLabel label = reference.read();

        assertThat(reference, not(equalTo(label)));
        assertThat(label, not(equalTo(reference)));
        assertThat(reference.isAddressEqual(label), is(true));
        assertThat(label.isAddressEqual(reference), is(true));
    }

    /** A reference, an item of a list and a full item of one issue correspond, but no two of them are equal. */
    @Test
    public void referenceListedAndFullItemCorrespondButAreNotEqual() {
        answers.put("GET /repos/o/r/issues", "[" + issue(5, 50, "Broken", ",'labels':[]") + "]");
        answers.put("GET /repos/o/r/issues/5", issue(5, 50, "Broken", ",'body':'text','labels':[" + LABEL + "]"));
        GHIssueReference reference = repository.issue(5);
        GHIssue summary = repository.issues().items().toList().get(0);
        GHIssue full = reference.read();

        assertThat(reference.correspondsTo(summary), is(true));
        assertThat(summary.correspondsTo(reference), is(true));
        assertThat(summary.correspondsTo(full), is(true));
        assertThat(full.correspondsTo(summary), is(true));
        assertThat(reference.correspondsTo(full), is(true));
        assertThat(full.correspondsTo(reference), is(true));
        assertThat(reference, not(equalTo(summary)));
        assertThat(summary, not(equalTo(full)));
        assertThat(reference, not(equalTo(full)));
    }

    /** A set of references uses equals, so references to one address are one element. */
    @Test
    public void setOfReferencesDeduplicatesEqualAddresses() {
        Set<GHLabelReference> references = new HashSet<>();
        references.add(repository.label("kind/bug"));
        references.add(repository.label("kind/bug"));
        references.add(repository.label("kind/feature"));

        assertThat(references, hasSize(2));

        List<GHLabelReference> distinct = new ArrayList<>(references);
        assertThat(distinct.stream().filter(r -> r.isAddressEqual(repository.label("kind/bug"))).count(), is(1L));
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

    /** A summary and a full object do not correspond when a field that both have is different. */
    @Test
    public void summaryAndChangedFullObjectDoNotCorrespond() {
        answers.put("GET /repos/o/r/commits", "[{" + COMMIT + "}]");
        answers.put("GET /repos/o/r/commits/abc", "{" + COMMIT.replace("Fix it", "Fix that") + "}");
        GHCommitSummary summary = repository.commits().items().toList().get(0);
        GHCommit full = repository.commit("abc").read();

        assertThat(full.isAddressEqual(summary), is(true));
        assertThat(full.correspondsTo(summary), is(false));
        assertThat(summary.correspondsTo(full), is(false));
    }

    /** A summary and a full object are never equal, because their records have different types. They can correspond. */
    @Test
    public void summaryAndFullObjectCorrespondButAreNotEqual() {
        answers.put("GET /repos/o/r/commits", "[{" + COMMIT + "}]");
        answers.put("GET /repos/o/r/commits/abc", "{" + COMMIT + "}");
        GHCommitSummary summary = repository.commits().items().toList().get(0);
        GHCommit full = repository.commit("abc").read();

        assertThat(full, not(equalTo(summary)));
        assertThat(summary, not(equalTo(full)));
        assertThat(full.isAddressEqual(summary), is(true));
        assertThat(full.correspondsTo(summary), is(true));
        assertThat(summary.correspondsTo(full), is(true));
    }

    /** Two references to one address are equal, because each one has the same address and no data. */
    @Test
    public void twoReferencesToOneAddressAreEqual() {
        GHLabelReference first = repository.label("kind/bug");
        GHLabelReference second = repository.label("kind/bug");

        assertThat(first, equalTo(second));
        assertThat(first.hashCode(), is(second.hashCode()));
        assertThat(first.isAddressEqual(second), is(true));
        assertThat(first.correspondsTo(second), is(true));
        assertThat(first.correspondsTo(null), is(false));
    }
}
