package java.util.stream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * Wormhole NX jdk-extras: eager, list-backed implementation of java.util.stream.Stream covering
 * the operations the engine uses. Every intermediate operation materialises a new list, which is
 * fine for the small collections involved (systems, doors, hardpoints, mod entries).
 */
public class ListStream<T> implements Stream<T> {
    private final List<T> items;

    protected ListStream(List<T> items) {
        this.items = items;
    }

    public static <T> Stream<T> fromCollection(Collection<? extends T> collection) {
        return new ListStream<T>(new ArrayList<T>(collection));
    }

    public static <T> Stream<T> fromList(List<T> list) {
        return new ListStream<T>(list);
    }

    @SafeVarargs
    public static <T> Stream<T> of(T... values) {
        return new ListStream<T>(new ArrayList<T>(Arrays.asList(values)));
    }

    public static <T> Stream<T> empty() {
        return new ListStream<T>(new ArrayList<T>());
    }

    public Stream<T> filter(Predicate<? super T> predicate) {
        List<T> out = new ArrayList<T>();
        for (T t : items) {
            if (predicate.test(t)) {
                out.add(t);
            }
        }
        return new ListStream<T>(out);
    }

    @Override
    public <R> Stream<R> map(Function<? super T, ? extends R> mapper) {
        List<R> out = new ArrayList<R>(items.size());
        for (T t : items) {
            out.add(mapper.apply(t));
        }
        return new ListStream<R>(out);
    }

    public <R> Stream<R> flatMap(Function<? super T, ? extends Stream<? extends R>> mapper) {
        List<R> out = new ArrayList<R>();
        for (T t : items) {
            Stream<? extends R> inner = mapper.apply(t);
            if (inner != null) {
                Iterator<? extends R> it = inner.iterator();
                while (it.hasNext()) {
                    out.add(it.next());
                }
            }
        }
        return new ListStream<R>(out);
    }

    public Stream<T> distinct() {
        return new ListStream<T>(new ArrayList<T>(new LinkedHashSet<T>(items)));
    }

    @SuppressWarnings("unchecked")
    public Stream<T> sorted() {
        List<T> out = new ArrayList<T>(items);
        Collections.sort((List) out);
        return new ListStream<T>(out);
    }

    public Stream<T> sorted(Comparator<? super T> comparator) {
        List<T> out = new ArrayList<T>(items);
        Collections.sort(out, comparator);
        return new ListStream<T>(out);
    }

    public Stream<T> peek(Consumer<? super T> action) {
        for (T t : items) {
            action.accept(t);
        }
        return this;
    }

    public Stream<T> limit(long maxSize) {
        int n = (int) Math.min(maxSize, items.size());
        return new ListStream<T>(new ArrayList<T>(items.subList(0, n)));
    }

    public Stream<T> skip(long n) {
        int from = (int) Math.min(n, items.size());
        return new ListStream<T>(new ArrayList<T>(items.subList(from, items.size())));
    }

    public void forEach(Consumer<? super T> action) {
        for (T t : items) {
            action.accept(t);
        }
    }

    public void forEachOrdered(Consumer<? super T> action) {
        forEach(action);
    }

    public <R, A> R collect(Collector<? super T, A, R> collector) {
        A container = collector.supplier().get();
        BiConsumer<A, ? super T> accumulator = collector.accumulator();
        for (T t : items) {
            accumulator.accept(container, t);
        }
        return collector.finisher().apply(container);
    }

    public List<T> toList() {
        return Collections.unmodifiableList(new ArrayList<T>(items));
    }

    public Object[] toArray() {
        return items.toArray();
    }

    public <A> A[] toArray(IntFunction<A[]> generator) {
        return items.toArray(generator.apply(items.size()));
    }

    public T reduce(T identity, BinaryOperator<T> accumulator) {
        T result = identity;
        for (T t : items) {
            result = accumulator.apply(result, t);
        }
        return result;
    }

    public Optional<T> reduce(BinaryOperator<T> accumulator) {
        if (items.isEmpty()) {
            return Optional.empty();
        }
        T result = items.get(0);
        for (int i = 1; i < items.size(); i++) {
            result = accumulator.apply(result, items.get(i));
        }
        return Optional.of(result);
    }

    public Optional<T> min(Comparator<? super T> comparator) {
        if (items.isEmpty()) {
            return Optional.empty();
        }
        T best = items.get(0);
        for (T t : items) {
            if (comparator.compare(t, best) < 0) {
                best = t;
            }
        }
        return Optional.of(best);
    }

    public Optional<T> max(Comparator<? super T> comparator) {
        if (items.isEmpty()) {
            return Optional.empty();
        }
        T best = items.get(0);
        for (T t : items) {
            if (comparator.compare(t, best) > 0) {
                best = t;
            }
        }
        return Optional.of(best);
    }

    public long count() {
        return items.size();
    }

    public boolean anyMatch(Predicate<? super T> predicate) {
        for (T t : items) {
            if (predicate.test(t)) {
                return true;
            }
        }
        return false;
    }

    public boolean allMatch(Predicate<? super T> predicate) {
        for (T t : items) {
            if (!predicate.test(t)) {
                return false;
            }
        }
        return true;
    }

    public boolean noneMatch(Predicate<? super T> predicate) {
        return !anyMatch(predicate);
    }

    public Optional<T> findFirst() {
        return items.isEmpty() ? Optional.<T>empty() : Optional.of(items.get(0));
    }

    public Optional<T> findAny() {
        return findFirst();
    }

    public Iterator<T> iterator() {
        return items.iterator();
    }

    public void close() {
    }
}
