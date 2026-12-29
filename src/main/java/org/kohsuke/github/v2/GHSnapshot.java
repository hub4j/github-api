package org.kohsuke.github.v2;

/**
 * What GitHub returned for one object at one time. A snapshot never changes: methods that change the object on GitHub
 * return a new snapshot.
 * <p>
 * A getter returns null when GitHub did not send the field. It returns an empty list when GitHub sent an empty list.
 * <p>
 * Two snapshots are equal when they have the same address and GitHub sent the same values, so a set of snapshots holds
 * one object for each address and content.
 * <p>
 * Only this library implements this interface. Later versions can add methods to it.
 */
public interface GHSnapshot {

}
