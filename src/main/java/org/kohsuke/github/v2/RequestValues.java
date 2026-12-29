package org.kohsuke.github.v2;

/**
 * Values that the library sends besides the caller's options, such as the required values of a create request.
 */
final class RequestValues extends GHOptions<RequestValues> {

    static RequestValues copyOf(GHOptions<?> options) {
        RequestValues copy = new RequestValues();
        options.snapshot().forEach((name, value) -> {
            if (value == null) {
                copy.clear(name);
            } else {
                copy.put(name, value);
            }
        });
        return copy;
    }

    @Override
    RequestValues newInstance() {
        return new RequestValues();
    }

    /** Sends this value if the caller left it out, because GitHub requires it. */
    RequestValues orDefault(String name, Object value) {
        return snapshot().containsKey(name) ? this : put(name, value);
    }

    /** Sends null for each of these values that the caller left out, because GitHub requires them. */
    RequestValues orNull(String... names) {
        for (String name : names) {
            if (!snapshot().containsKey(name)) {
                clear(name);
            }
        }
        return this;
    }
}
