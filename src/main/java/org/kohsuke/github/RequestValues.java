package org.kohsuke.github;

/**
 * Values that the library sends besides the caller's options, such as the required values of a create request.
 */
final class RequestValues extends GHOptions<RequestValues> {

    static RequestValues copyOf(GHOptions<?> options) {
        RequestValues copy = new RequestValues();
        options.snapshot().forEach(copy::put);
        return copy;
    }

    @Override
    RequestValues newInstance() {
        return new RequestValues();
    }
}
