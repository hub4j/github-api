/*
 * The MIT License
 *
 * Copyright (c) 2010, Kohsuke Kawaguchi
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.kohsuke.github.internal;

import edu.umd.cs.findbugs.annotations.NonNull;
import org.apache.commons.io.IOUtils;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubRequest;
import org.kohsuke.github.PagedIterable;
import org.kohsuke.github.connector.GitHubConnectorResponse;
import org.kohsuke.github.function.InputStreamFunction;
import org.kohsuke.github.internal.graphql.response.GHGraphQLResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.annotation.Nonnull;

// TODO: Auto-generated Javadoc
/**
 * A thin helper for {@link GitHubRequestBuilder} that includes {@link GitHubClient}.
 *
 * @author Kohsuke Kawaguchi
 */
public class Requester extends GitHubRequestBuilder<Requester> {

    private static final AtomicReference<Function<GitHub, Requester>> FACTORY = new AtomicReference<>();

    /**
     * Helper function to make it easy to pull streams.
     *
     * Copies an input stream to an in-memory input stream. The performance on this is not great but
     * {@link GitHubConnectorResponse#bodyStream()} is closed at the end of every call to
     * {@link GitHubClient#sendRequest(GitHubRequest, GitHubClient.BodyHandler)}, so any reads to the original input
     * stream must be completed before then. There are a number of deprecated methods that return {@link InputStream}.
     * This method keeps all of them using the same code path.
     *
     * @param inputStream
     *            the input stream to be copied
     * @return an in-memory copy of the passed input stream
     * @throws IOException
     *             if an error occurs while copying the stream
     */
    @NonNull public static InputStream copyInputStream(InputStream inputStream) throws IOException {
        return new ByteArrayInputStream(IOUtils.toByteArray(inputStream));
    }

    /**
     * Creates a request that belongs to a {@link GitHub}. Objects read from the response can send their own requests.
     *
     * @param gitHub
     *            the instance to send the request with
     * @return a new request
     */
    @Nonnull
    public static Requester of(@Nonnull GitHub gitHub) {
        Objects.requireNonNull(gitHub, "gitHub");
        // Any GitHub instance means the class is initialized, which sets the factory
        return FACTORY.get().apply(gitHub);
    }

    /**
     * Sets how {@link #of(GitHub)} creates requests. Only {@link GitHub} can call this. It does so when its class is
     * initialized.
     *
     * @param factory
     *            creates a request for an instance
     * @throws IllegalCallerException
     *             if any other class calls this method
     */
    public static void setFactory(@Nonnull Function<GitHub, Requester> factory) {
        if (StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass() != GitHub.class) {
            throw new IllegalCallerException("Only GitHub can set the factory");
        }
        FACTORY.set(factory);
    }

    /** The client. */
    /* private */ final transient GitHubClient client;

    /**
     * Instantiates a new requester.
     *
     * @param client
     *            the client
     */
    public Requester(GitHubClient client) {
        super(client.access());
        this.client = client;
        this.withApiUrl(client.getApiUrl());
    }

    /**
     * Sends a request and parses the response into the given type via databinding.
     *
     * @param <T>
     *            the type parameter
     * @param type
     *            the type
     * @return an instance of {@code T}
     * @throws IOException
     *             if the server returns 4xx/5xx responses.
     */
    public <T> T fetch(@Nonnull Class<T> type) throws IOException {
        return client.sendRequest(this, (connectorResponse) -> GitHubResponse.parseBody(connectorResponse, type))
                .body();
    }

    /**
     * Sends a request and parses the response into the given type via databinding in GraphQL response.
     *
     * @param <T>
     *            the type parameter
     * @param <S>
     *            the type of the data in the response
     * @param type
     *            the type
     * @return an instance of {@code GHGraphQLResponse<T>}
     * @throws IOException
     *             if the server returns 4xx/5xx responses.
     */
    public <T extends GHGraphQLResponse<S>, S> S fetchGraphQL(@Nonnull Class<T> type) throws IOException {
        T response = fetch(type);

        if (!response.isSuccessful()) {
            throw new IOException("GraphQL request failed by:" + response.getErrorMessages());
        }

        return response.getData();
    }

    /**
     * Makes a request and just obtains the HTTP status code. Method does not throw exceptions for many status codes
     * that would otherwise throw.
     *
     * @return the int
     * @throws IOException
     *             the io exception
     */
    public int fetchHttpStatusCode() throws IOException {
        return client.sendRequest(build(), null).statusCode();
    }

    /**
     * Like {@link #fetch(Class)} but updates an existing object instead of creating a new instance.
     *
     * @param <T>
     *            the type parameter
     * @param existingInstance
     *            the existing instance
     * @return the updated instance
     * @throws IOException
     *             the io exception
     */
    public <T> T fetchInto(@Nonnull T existingInstance) throws IOException {
        return client
                .sendRequest(this, (connectorResponse) -> GitHubResponse.parseBody(connectorResponse, existingInstance))
                .body();
    }

    /**
     * Sends the request and keeps the headers of the answer.
     *
     * @param <T>
     *            the type of the body
     * @param handler
     *            reads the body
     * @return the answer
     * @throws IOException
     *             if the request fails
     */
    public <T> GitHubResponse<T> fetchResponse(@Nonnull GitHubClient.BodyHandler<T> handler) throws IOException {
        return client.sendRequest(this, handler);
    }

    /**
     * Response input stream. There are scenarios where direct stream reading is needed, however it is better to use
     * {@link #fetch(Class)} where possible.
     *
     * @param <T>
     *            the generic type
     * @param handler
     *            the handler
     * @return the t
     * @throws IOException
     *             the io exception
     */
    public <T> T fetchStream(@Nonnull InputStreamFunction<T> handler) throws IOException {
        return client.sendRequest(this, (connectorResponse) -> handler.apply(connectorResponse.bodyStream())).body();
    }

    /**
     * Sends a request to the specified URL and checks that it is successful.
     *
     * @throws IOException
     *             the io exception
     */
    public void send() throws IOException {
        // Send expects there to be some body response, but doesn't care what it is.
        // If there isn't a body, this will throw.
        client.sendRequest(this, (connectorResponse) -> GitHubResponse.getBodyAsString(connectorResponse));
    }

    /**
     * Sends a GraphQL request with no response
     *
     * @throws IOException
     *             the io exception
     */
    public void sendGraphQL() throws IOException {
        fetchGraphQL(GHGraphQLResponse.ObjectResponse.class);
    }

    /**
     * Creates {@link PagedIterable}{@code <R>} from this builder using the provided {@link Consumer}{@code <R>}.
     * <p>
     * This method and the {@link PagedIterable}{@code <R>} do not actually begin fetching data until
     * {@link Iterator#next()} or {@link Iterator#hasNext()} are called.
     * </p>
     *
     * @param <P>
     *            the page type for the pages returned from
     * @param <R>
     *            the element type for the pages returned from
     * @param pageType
     *            the type of the pages to retrieve.
     * @param itemType
     *            the type of each item
     * @param itemInitializer
     *            the consumer to execute on each paged item retrieved.
     * @return the {@link PagedIterable} for this builder.
     */
    public <P extends GitHubPage<R>, R> PagedIterable<R> toIterable(Class<P> pageType,
            Class<R> itemType,
            Consumer<R> itemInitializer) {
        return client.access().toIterable(toPaginatedEndpoint(pageType, itemType, itemInitializer));
    }

    /**
     * Creates {@link PagedIterable}{@code <R>} from this builder using the provided {@link Consumer}{@code <R>}.
     * <p>
     * This method and the {@link PagedIterable}{@code <R>} do not actually begin fetching data until
     * {@link Iterator#next()} or {@link Iterator#hasNext()} are called.
     * </p>
     *
     * @param <R>
     *            the element type for the pages returned from
     * @param receiverType
     *            the type of the array to retrieve.
     * @param itemInitializer
     *            the consumer to execute on each paged item retrieved.
     * @return the {@link PagedIterable} for this builder.
     */
    public <R> PagedIterable<R> toIterable(Class<R[]> receiverType, Consumer<R> itemInitializer) {
        GitHubRequest request = buildPagedRequest();
        return client.access()
                .toIterable(PaginatedEndpoint.ofArrayEndpoint(client, request, receiverType, itemInitializer));
    }

    /**
     * Creates an endpoint for the pages this request returns.
     *
     * @param <P>
     *            the type of each page
     * @param <R>
     *            the type of each item
     * @param pageType
     *            the type of each page
     * @param itemType
     *            the type of each item
     * @param itemInitializer
     *            called with each item before it is returned, or null
     * @return the endpoint
     */
    public <P extends GitHubPage<R>, R> PaginatedEndpoint<P, R> toPaginatedEndpoint(Class<P> pageType,
            Class<R> itemType,
            Consumer<R> itemInitializer) {
        GitHubRequest request = buildPagedRequest();
        return new PaginatedEndpoint<>(client, request, pageType, itemType, itemInitializer);
    }

    /**
     * Prepares a list that GitHub sends as an array.
     *
     * @param <R>
     *            the type of the items
     * @param receiverType
     *            the type of the array
     * @return the pages and the items
     */
    public <R> PaginatedEndpoint<GitHubPage<R>, R> toPaginatedEndpoint(Class<R[]> receiverType) {
        return PaginatedEndpoint.ofArrayEndpoint(client, buildPagedRequest(), receiverType, null);
    }

    private GitHubRequest buildPagedRequest() {
        GitHubRequest request = build();
        if (!"GET".equals(request.method())) {
            throw new IllegalArgumentException("Request method \"GET\" is required for page iterator.");
        }
        return request;
    }
}
