package org.kohsuke.github.v2;

/**
 * One language of the code in a repository, and how much code there is in it.
 */
public class GHLanguage {

    private final String name;
    private final Long size;

    GHLanguage(String name, Long size) {
        this.name = name;
        this.size = size;
    }

    /**
     * Gets the name.
     *
     * @return the name, for example {@code Java}
     */
    public String getName() {
        return name;
    }

    /**
     * Gets the size of the code in bytes.
     *
     * @return the size
     */
    public Long getSize() {
        return size;
    }
}
