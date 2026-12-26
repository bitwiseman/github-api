package org.kohsuke.github;

import java.util.Collection;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;

import javax.annotation.Nonnull;

/**
 * Items that load one page at a time, from a list for which GitHub also sends the total.
 *
 * @param <T>
 *            the type of the items
 */
public final class PagedIterableWithTotal<T> extends PagedIterableV2<T> {

    /**
     * Wraps items that are already there, for tests.
     *
     * @param <T>
     *            the type of the items
     * @param items
     *            the items
     * @return an iterable that sends no requests
     */
    @Nonnull
    public static <T> PagedIterableWithTotal<T> of(@Nonnull Collection<? extends T> items) {
        List<T> copy = List.copyOf(items);
        return new PagedIterableWithTotal<>(pageSize -> copy, 0, copy::size);
    }

    private final LongSupplier total;

    PagedIterableWithTotal(IntFunction<Iterable<T>> source, int pageSize, LongSupplier total) {
        super(source, pageSize);
        this.total = total;
    }

    @Nonnull
    @Override
    public PagedIterableWithTotal<T> pageSize(int size) {
        return new PagedIterableWithTotal<>(source, checkPageSize(size), total);
    }

    /**
     * Reads how many items there are. Sends one request for the smallest page, whatever the number of items.
     *
     * @return the number of items when GitHub answered
     */
    public long readTotalCount() {
        return total.getAsLong();
    }
}
