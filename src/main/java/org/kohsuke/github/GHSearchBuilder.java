package org.kohsuke.github;

import org.apache.commons.lang3.StringUtils;
import org.kohsuke.github.internal.PaginatedEndpoint;
import org.kohsuke.github.internal.SearchResult;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;

// TODO: Auto-generated Javadoc
/**
 * Base class for various search builders.
 *
 * @author Kohsuke Kawaguchi
 * @param <T>
 *            the type parameter
 */
public abstract class GHSearchBuilder<T> extends GHQueryBuilder<T> {

    private final Class<T> itemType;

    /**
     * Data transfer object that receives the result of search.
     */
    private final Class<? extends SearchResult<T>> receiverType;
    /** The terms. */
    protected final List<String> terms = new ArrayList<String>();

    /**
     * Instantiates a new GH search builder.
     *
     * @param root
     *            the root
     * @param receiverType
     *            the receiver type
     */
    GHSearchBuilder(GitHub root, Class<? extends SearchResult<T>> receiverType, Class<T> itemType) {
        super(root);
        this.receiverType = receiverType;
        this.itemType = itemType;
        req.withUrlPath(getApiUrl());
        req.rateLimit(RateLimitTarget.SEARCH);
    }

    /**
     * Performs the search.
     *
     * @return the paged search iterable
     */
    @Override
    public PagedSearchIterable<T> list() {
        return list(null);
    }

    /**
     * Search terms.
     *
     * @param term
     *            the term
     * @return the gh query builder
     */
    public GHQueryBuilder<T> q(String term) {
        terms.add(term);
        return this;
    }

    /**
     * Gets api url.
     *
     * @return the api url
     */
    protected abstract String getApiUrl();

    PagedSearchIterable<T> list(Consumer<T> itemInitializer) {

        req.set("q", StringUtils.join(terms, " "));
        return new PagedSearchIterable<>(
                new PaginatedEndpoint<>(root().getClient(), req.build(), receiverType, itemType, itemInitializer));
    }

    /**
     * Add a search term with qualifier.
     *
     * If {@code value} is empty or {@code null}, all terms with the current qualifier will be removed.
     *
     * @param qualifier
     *            the qualifier for this term
     * @param value
     *            the value for this term. If empty or null, all terms with the current qualifier will be removed.
     * @return the gh query builder
     */
    GHQueryBuilder<T> q(@Nonnull final String qualifier, @CheckForNull final String value) {
        if (StringUtils.isEmpty(qualifier)) {
            throw new IllegalArgumentException("qualifier cannot be null or empty");
        }
        if (StringUtils.isEmpty(value)) {
            final String removeQualifier = qualifier + ":";
            terms.removeIf(term -> term.startsWith(removeQualifier));
        } else {
            terms.add(qualifier + ":" + value);
        }
        return this;
    }
}
