package java.util.stream;

import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * Wormhole NX jdk-extras: the java.util.stream.Stream interface (callers compiled against the JDK
 * invoke it as an interface), implemented eagerly by {@link ListStream}.
 */
public interface Stream<T> {
    static <T> Stream<T> fromCollection(Collection<? extends T> collection) {
        return ListStream.fromCollection(collection);
    }

    static <T> Stream<T> fromList(List<T> list) {
        return ListStream.fromList(list);
    }

    @SafeVarargs
    static <T> Stream<T> of(T... values) {
        return ListStream.of(values);
    }

    static <T> Stream<T> empty() {
        return ListStream.empty();
    }

    Stream<T> filter(Predicate<? super T> predicate);

    <R> Stream<R> map(Function<? super T, ? extends R> mapper);

    <R> Stream<R> flatMap(Function<? super T, ? extends Stream<? extends R>> mapper);

    Stream<T> distinct();

    Stream<T> sorted();

    Stream<T> sorted(Comparator<? super T> comparator);

    Stream<T> peek(Consumer<? super T> action);

    Stream<T> limit(long maxSize);

    Stream<T> skip(long n);

    void forEach(Consumer<? super T> action);

    void forEachOrdered(Consumer<? super T> action);

    <R, A> R collect(Collector<? super T, A, R> collector);

    List<T> toList();

    Object[] toArray();

    <A> A[] toArray(IntFunction<A[]> generator);

    T reduce(T identity, BinaryOperator<T> accumulator);

    Optional<T> reduce(BinaryOperator<T> accumulator);

    Optional<T> min(Comparator<? super T> comparator);

    Optional<T> max(Comparator<? super T> comparator);

    long count();

    boolean anyMatch(Predicate<? super T> predicate);

    boolean allMatch(Predicate<? super T> predicate);

    boolean noneMatch(Predicate<? super T> predicate);

    Optional<T> findFirst();

    Optional<T> findAny();

    Iterator<T> iterator();

    void close();
}
