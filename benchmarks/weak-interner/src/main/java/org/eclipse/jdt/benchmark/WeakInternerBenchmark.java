package org.eclipse.jdt.benchmark;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.internal.core.util.WeakHashSet;
import org.eclipse.jdt.internal.core.util.WeakConcurrentCache;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 8)
@Measurement(iterations = 12)
@Fork(2)
@Threads(1)
@State(Scope.Thread)
public class WeakInternerBenchmark {
    private static final int OPERATIONS = 32_768;

    @Param({"JDT", "BRANCH", "PUT_IF_ABSENT", "STRONG_LOOKUP"})
    public String implementation;

    @Param({"0", "50", "100"})
    public int hitPercent;

    private Interner cache;
    private String[] seeds;
    private String[] candidates;

    @Setup(Level.Iteration)
    public void setup() {
        cache = switch (implementation) {
            case "JDT" -> new JdtInterner();
            case "BRANCH" -> new BranchInterner();
            case "PUT_IF_ABSENT" -> new ConcurrentInterner(false);
            case "STRONG_LOOKUP" -> new ConcurrentInterner(true);
            default -> throw new IllegalArgumentException(implementation);
        };
        seeds = new String[OPERATIONS];
        candidates = new String[OPERATIONS];
        int hits = OPERATIONS * hitPercent / 100;
        for (int i = 0; i < OPERATIONS; i++) {
            seeds[i] = "seed-" + i;
            cache.intern(seeds[i]);
            candidates[i] = i < hits ? new String(seeds[i].toCharArray()) : "miss-" + i;
        }
        Random random = new Random(0x5eed);
        for (int i = candidates.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            String tmp = candidates[i];
            candidates[i] = candidates[j];
            candidates[j] = tmp;
        }
    }

    @Benchmark
    @OperationsPerInvocation(OPERATIONS)
    public void intern(Blackhole blackhole) {
        for (String candidate : candidates) {
            blackhole.consume(cache.intern(candidate));
        }
        Reference.reachabilityFence(seeds);
        Reference.reachabilityFence(candidates);
    }

    interface Interner {
        String intern(String candidate);
    }

    static final class JdtInterner implements Interner {
        private final WeakHashSet<String> cache = new WeakHashSet<>();

        @Override
        public String intern(String candidate) {
            synchronized (cache) {
                return cache.add(candidate);
            }
        }
    }

    static final class BranchInterner implements Interner {
        private final WeakConcurrentCache<String> cache = new WeakConcurrentCache<>(20);

        @Override
        public String intern(String candidate) {
            return cache.get(candidate);
        }
    }

    static final class ConcurrentInterner implements Interner {
        private final ReferenceQueue<String> queue = new ReferenceQueue<>();
        private final ConcurrentHashMap<Key, Key> entries = new ConcurrentHashMap<>();
        private final boolean useStrongLookup;

        ConcurrentInterner(boolean useStrongLookup) {
            this.useStrongLookup = useStrongLookup;
        }

        @Override
        public String intern(String candidate) {
            Objects.requireNonNull(candidate);
            try {
                drainQueue();
                if (useStrongLookup) {
                    Lookup lookup = new Lookup(candidate);
                    Key existing = entries.get(lookup);
                    if (existing != null) {
                        String canonical = existing.get();
                        if (canonical != null) {
                            return canonical;
                        }
                        entries.remove(existing, existing);
                    }
                }
                Key probe = new Key(candidate, queue);
                for (;;) {
                    Key existing = entries.putIfAbsent(probe, probe);
                    if (existing == null) {
                        return candidate;
                    }
                    String canonical = existing.get();
                    if (canonical != null) {
                        return canonical;
                    }
                    entries.remove(existing, existing);
                }
            } finally {
                Reference.reachabilityFence(candidate);
            }
        }

        private void drainQueue() {
            for (int i = 0; i < 16; i++) {
                Reference<? extends String> ref = queue.poll();
                if (ref == null) {
                    return;
                }
                entries.remove(ref, ref);
            }
        }
    }

    private static final class Key extends WeakReference<String> {
        private final int hash;

        Key(String value, ReferenceQueue<String> queue) {
            super(value, queue);
            hash = value.hashCode();
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            String value = get();
            if (value == null) {
                return false;
            }
            if (other instanceof Key key) {
                String otherValue = key.get();
                return otherValue != null && value.equals(otherValue);
            }
            return other instanceof Lookup lookup && value.equals(lookup.value());
        }
    }

    private record Lookup(String value) {
        @Override
        public int hashCode() {
            return value.hashCode();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (other instanceof Key key) {
                String referent = key.get();
                return referent != null && value.equals(referent);
            }
            return other instanceof Lookup lookup && value.equals(lookup.value());
        }
    }
}
