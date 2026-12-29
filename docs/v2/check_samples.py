"""Compiles the ```java samples of a guide against the POC. Usage: check_samples.py CLASSPATH FILE.md..."""
import pathlib
import re
import subprocess
import sys
import tempfile

RENAMED = "GHRepository GHPullRequest GHIssue GHIssueComment GHIssueState GHLabel GHUser GHOrganization GHCommit GHBranch GHBranchProtection GHRelease GHWorkflow GHWorkflowRun GHWorkflowJob GHPullRequestReviewComment PagedIterable HttpException".split()
FIELDS = """static GitHub github; static GHRepositoryReference repo; static GHIssue issue; static GHPullRequestSummary summary; static GHPullRequest pull;
static boolean onlyMine; static GHReleaseReference release; static Path target; static byte[] content;
static String secret, signatureHeader, eventName; static byte[] body; static GHPayload payload;"""


def poc_names(code):
    # Enums nested in the old classes keep their names.
    return re.sub(r"\b(%s)\b(?!\.[A-Z])" % "|".join(RENAMED), r"\1V2", code)


failed = 0
for name in sys.argv[2:]:
    text = pathlib.Path(name).read_text()
    for number, block in enumerate(re.findall(r"```java\n(.*?)```", text, re.S), 1):
        source = "import java.util.*; import java.time.*; import java.net.*; import java.io.*; import java.nio.file.*; import java.nio.charset.*; import org.kohsuke.github.*;\nclass Sample { %s\nstatic void run() throws Exception {\n%s\n} }" % (
            poc_names(FIELDS), poc_names(block))
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder, "Sample.java")
            path.write_text(source)
            result = subprocess.run(["javac", "-proc:none", "-cp", sys.argv[1], "-d", folder, str(path)], capture_output=True, text=True)
        if result.returncode:
            failed += 1
            print("%s sample %d:\n%s" % (name, number, result.stderr))
print("failed: %d" % failed)
sys.exit(bool(failed))
