package org.kohsuke.github.v2;

/**
 * What GitHub returned for one object at one time. A snapshot never changes: methods that change the object on GitHub
 * return a new snapshot.
 * <p>
 * A getter returns null when GitHub did not send the field. It returns an empty list when GitHub sent an empty list.
 * <p>
 * Only this library implements this interface. Later versions can add methods to it.
 */
public interface GHSnapshot {

    /**
     * Tells whether two snapshots hold the same values. Unlike {@code equals}, this detects changes. A summary and a
     * full object never have the same content.
     *
     * @param other
     *            the snapshot to compare with
     * @return true if every value that GitHub sent is the same
     */
    default boolean sameContent(GHSnapshot other) {
        return this instanceof GHReference && other instanceof GHReference
                && ((GHReference) this).record().equals(((GHReference) other).record());
    }
}
