package org.kohsuke.github.v2;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Objects;

/**
 * A value that the library sends and never shows. Options print their values, and callers log options.
 */
record Secret(
    @JsonValue String value) {

    Secret {
        Objects.requireNonNull(value, "secret");
    }

    @Override
    public String toString() {
        return "(secret)";
    }
}
