package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.kohsuke.github.GHCommit;

import org.kohsuke.github.GHCommit.File;

/**
 * Represents the array of files in a commit returned by github.
 *
 * @author Stephen Horgan
 */
@SuppressFBWarnings(value = { "EI_EXPOSE_REP" }, justification = "Internal class, pages are not copied")
public class GHCommitFilesPage implements GitHubPage<GHCommit.File> {
    private File[] files;

    /**
     * Creates an empty page for JSON binding.
     */
    public GHCommitFilesPage() {
    }

    /**
     * Creates a page from files that are already loaded.
     *
     * @param files
     *            the files
     */
    public GHCommitFilesPage(File[] files) {
        this.files = files;
    }

    /**
     * Gets the files.
     *
     * @return the files
     */
    @Override
    public File[] getItems() {
        return files;
    }
}
