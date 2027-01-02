package org.kohsuke.github.v2;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

/**
 * Checks the two getters of a value that has an enum: one returns the constant and the other the text that GitHub sent.
 */
public class V2EnumsTest {

    private static final class Records extends Handler {
        private final List<LogRecord> logged = new ArrayList<>();

        @Override
        public void close() {
        }

        @Override
        public void flush() {
        }

        @Override
        public void publish(LogRecord entry) {
            logged.add(entry);
        }

        /** Gets the messages with a text, because other tests can log other values. */
        private List<String> with(String text) {
            return logged.stream().map(LogRecord::getMessage).filter(message -> message.contains(text)).toList();
        }
    }

    private static <T> T parse(String json, Class<T> type) {
        return GitHub.offline().parse(json.replace('\'', '"'), type);
    }

    private final Logger logger = Logger.getLogger("org.kohsuke.github.v2");

    private final Records records = new Records();

    /**
     * Creates the test.
     */
    public V2EnumsTest() {
    }

    /**
     * Collects what the library logs.
     */
    @Before
    public void listen() {
        logger.addHandler(records);
    }

    /**
     * A list has a list of texts, in the same order.
     */
    @Test
    public void listOfTexts() {
        GHPullRequestRule rule = (GHPullRequestRule) parse(
                "{'type':'pull_request','parameters':{'allowed_merge_methods':['squash','new_way']}}",
                GHRepositoryRule.class);
        assertThat(rule.getAllowedMergeMethods(), contains(GHMergeMethod.SQUASH, GHMergeMethod.UNKNOWN));
        assertThat(rule.getAllowedMergeMethodsString(), contains("squash", "new_way"));

        GHPullRequestRule other = (GHPullRequestRule) parse("{'type':'pull_request'}", GHRepositoryRule.class);
        assertThat(other.getAllowedMergeMethods(), nullValue());
        assertThat(other.getAllowedMergeMethodsString(), nullValue());
    }

    /**
     * A program that polls would fill its log if every call of a getter wrote a line.
     */
    @Test
    public void logsEachUnknownValueOnce() {
        for (int i = 0; i < 3; i++) {
            GHIssue issue = parse("{'state':'logged_once'}", GHIssue.class);
            assertThat(issue.getState(), is(GHIssueState.UNKNOWN));
            assertThat(issue.getState(), is(GHIssueState.UNKNOWN));
        }
        assertThat(records.with("logged_once"), contains(containsString("GHIssueState")));
        assertThat(records.logged.get(0).getLevel(), is(Level.WARNING));

        parse("{'state':'logged_twice'}", GHIssue.class).getState();
        parse("{'state':'logged_twice'}", GHMilestone.class).getState();
        assertThat("another enum is another value",
                records.with("logged_twice"),
                contains(containsString("GHIssueState"), containsString("GHMilestoneState")));
    }

    /**
     * Only so many values stay in memory. The library forgets them all when there are more, so it can log one again.
     */
    @Test
    public void remembersALimitedNumberOfValues() {
        for (int i = 0; i <= EnumText.LIMIT; i++) {
            EnumText.parse("many" + i + "_", GHIssueState.UNKNOWN);
        }
        assertThat(records.with("many"), hasSize(EnumText.LIMIT + 1));

        EnumText.parse("many" + EnumText.LIMIT + "_", GHIssueState.UNKNOWN);
        assertThat(records.with("many"), hasSize(EnumText.LIMIT + 1));
        for (int i = 0; i < EnumText.LIMIT; i++) {
            EnumText.parse("many" + i + "_", GHIssueState.UNKNOWN);
        }
        assertThat(records.with("many").size(), greaterThan(EnumText.LIMIT + 1));
    }

    /**
     * Stops collecting.
     */
    @After
    public void stopListening() {
        logger.removeHandler(records);
    }

    /**
     * A known value, a new one and a missing one. An interface has both getters too.
     */
    @Test
    public void textBesideTheConstant() {
        GHIssueOrPullRequest known = parse("{'state':'closed','author_association':'FIRST_TIMER'}", GHIssue.class);
        assertThat(known.getState(), is(GHIssueState.CLOSED));
        assertThat(known.getStateString(), is("closed"));
        assertThat(known.getAuthorAssociation(), is(GHCommentAuthorAssociation.FIRST_TIMER));
        assertThat(known.getAuthorAssociationString(), is("FIRST_TIMER"));

        GHIssue unknown = parse("{'state':'Half-open'}", GHIssue.class);
        assertThat(unknown.getState(), is(GHIssueState.UNKNOWN));
        assertThat(unknown.getStateString(), is("Half-open"));

        GHIssue missing = parse("{}", GHIssue.class);
        assertThat(missing.getState(), nullValue());
        assertThat(missing.getStateString(), nullValue());
    }

    /**
     * The text is what GitHub sent, also if the constant has another name.
     */
    @Test
    public void textOfAnOddValue() {
        GHReaction reaction = parse("{'content':'+1'}", GHReaction.class);
        assertThat(reaction.getContent(), is(GHReactionContent.PLUS_ONE));
        assertThat(reaction.getContentString(), is("+1"));
    }

    /**
     * GitHub itself sends {@code unknown} while it works out whether a pull request can merge. That is no surprise, so
     * the library does not log it, and the text tells it from a value that is new.
     */
    @Test
    public void unknownFromGitHub() {
        GHPullRequest waiting = parse("{'mergeable_state':'unknown'}", GHPullRequest.class);
        assertThat(waiting.getMergeableState(), is(GHMergeableState.UNKNOWN));
        assertThat(waiting.getMergeableStateString(), is("unknown"));
        assertThat(records.with("GHMergeableState"), empty());

        GHPullRequest newer = parse("{'mergeable_state':'on_fire'}", GHPullRequest.class);
        assertThat(newer.getMergeableState(), is(GHMergeableState.UNKNOWN));
        assertThat(newer.getMergeableStateString(), is("on_fire"));
        assertThat(records.with("GHMergeableState"), contains(containsString("on_fire")));
    }
}
