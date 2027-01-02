package org.kohsuke.github.v2.internal;

import java.util.List;

import javax.annotation.CheckForNull;

/** What matters in the answer to a mutation: GitHub reports errors with status 200. */
record GraphQLResponse(
    @CheckForNull List<Error> errors) {

    /** One error. */
    record Error(
        String message) {
    }

    List<String> errorMessages() {
        return errors == null ? List.of() : errors.stream().map(Error::message).toList();
    }
}
