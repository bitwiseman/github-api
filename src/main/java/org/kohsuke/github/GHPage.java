package org.kohsuke.github;

/**
 * One page of a list that GitHub sends inside an object, together with the total.
 *
 * @param <T>
 *            the type of the items
 */
abstract class GHPage<T> implements GitHubPage<T> {

    private final T[] items;
    private final long totalCount;

    GHPage(long totalCount, T[] items) {
        this.totalCount = totalCount;
        this.items = items;
    }

    @Override
    public final T[] getItems() {
        return items;
    }

    final long totalCount() {
        return totalCount;
    }
}
