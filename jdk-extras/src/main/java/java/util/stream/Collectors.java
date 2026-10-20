package java.util.stream;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Wormhole NX jdk-extras: the collectors the engine uses. */
public final class Collectors {
    private Collectors() {
    }

    private static final class SimpleCollector<T, A, R> implements Collector<T, A, R> {
        private final Supplier<A> supplier;
        private final BiConsumer<A, T> accumulator;
        private final Function<A, R> finisher;

        SimpleCollector(Supplier<A> supplier, BiConsumer<A, T> accumulator, Function<A, R> finisher) {
            this.supplier = supplier;
            this.accumulator = accumulator;
            this.finisher = finisher;
        }

        @Override
        public Supplier<A> supplier() {
            return supplier;
        }

        @Override
        public BiConsumer<A, T> accumulator() {
            return accumulator;
        }

        @Override
        public Function<A, R> finisher() {
            return finisher;
        }
    }

    public static <T> Collector<T, List<T>, List<T>> toList() {
        return new SimpleCollector<T, List<T>, List<T>>(
                new Supplier<List<T>>() {
                    @Override
                    public List<T> get() {
                        return new ArrayList<T>();
                    }
                },
                new BiConsumer<List<T>, T>() {
                    @Override
                    public void accept(List<T> list, T t) {
                        list.add(t);
                    }
                },
                new Function<List<T>, List<T>>() {
                    @Override
                    public List<T> apply(List<T> list) {
                        return list;
                    }
                });
    }

    public static <T> Collector<T, Set<T>, Set<T>> toSet() {
        return new SimpleCollector<T, Set<T>, Set<T>>(
                new Supplier<Set<T>>() {
                    @Override
                    public Set<T> get() {
                        return new HashSet<T>();
                    }
                },
                new BiConsumer<Set<T>, T>() {
                    @Override
                    public void accept(Set<T> set, T t) {
                        set.add(t);
                    }
                },
                new Function<Set<T>, Set<T>>() {
                    @Override
                    public Set<T> apply(Set<T> set) {
                        return set;
                    }
                });
    }

    public static <T, K, V> Collector<T, Map<K, V>, Map<K, V>> toMap(final Function<? super T, ? extends K> keyMapper,
                                                                     final Function<? super T, ? extends V> valueMapper) {
        return new SimpleCollector<T, Map<K, V>, Map<K, V>>(
                new Supplier<Map<K, V>>() {
                    @Override
                    public Map<K, V> get() {
                        return new HashMap<K, V>();
                    }
                },
                new BiConsumer<Map<K, V>, T>() {
                    @Override
                    public void accept(Map<K, V> map, T t) {
                        K key = keyMapper.apply(t);
                        if (map.containsKey(key)) {
                            throw new IllegalStateException("Duplicate key " + key);
                        }
                        map.put(key, valueMapper.apply(t));
                    }
                },
                new Function<Map<K, V>, Map<K, V>>() {
                    @Override
                    public Map<K, V> apply(Map<K, V> map) {
                        return map;
                    }
                });
    }

    public static Collector<CharSequence, StringBuilder, String> joining() {
        return joining("", "", "");
    }

    public static Collector<CharSequence, StringBuilder, String> joining(CharSequence delimiter) {
        return joining(delimiter, "", "");
    }

    public static Collector<CharSequence, StringBuilder, String> joining(final CharSequence delimiter,
                                                                         final CharSequence prefix,
                                                                         final CharSequence suffix) {
        return new SimpleCollector<CharSequence, StringBuilder, String>(
                new Supplier<StringBuilder>() {
                    @Override
                    public StringBuilder get() {
                        return new StringBuilder();
                    }
                },
                new BiConsumer<StringBuilder, CharSequence>() {
                    @Override
                    public void accept(StringBuilder sb, CharSequence s) {
                        if (sb.length() > 0) {
                            sb.append(delimiter);
                        }
                        sb.append(s);
                    }
                },
                new Function<StringBuilder, String>() {
                    @Override
                    public String apply(StringBuilder sb) {
                        return prefix.toString() + sb.toString() + suffix.toString();
                    }
                });
    }
}
