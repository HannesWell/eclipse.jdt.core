package org.eclipse.jdt.benchmark;

import java.lang.ref.Reference;
import java.util.Random;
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
@Fork(value = 2, jvmArgsAppend = "--enable-preview")
@Threads(1)
@State(Scope.Thread)
public class WeakInternerBenchmark {
    private static final int OPERATIONS = 32_768;

    @Param({"JDT", "BRANCH"})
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

}
