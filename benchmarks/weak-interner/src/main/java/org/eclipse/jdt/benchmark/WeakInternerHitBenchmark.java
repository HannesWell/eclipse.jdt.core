package org.eclipse.jdt.benchmark;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
@Threads(1)
@State(Scope.Thread)
public class WeakInternerHitBenchmark {
    private static final int SIZE = 32_768;

    @Param({"JDT", "BRANCH", "PUT_IF_ABSENT", "STRONG_LOOKUP"})
    public String implementation;

    private WeakInternerBenchmark.Interner cache;
    private String[] seeds;
    private String[] candidates;
    private int index;

    @Setup(Level.Trial)
    public void setup() {
        cache = switch (implementation) {
            case "JDT" -> new WeakInternerBenchmark.JdtInterner();
            case "BRANCH" -> new WeakInternerBenchmark.BranchInterner();
            case "PUT_IF_ABSENT" -> new WeakInternerBenchmark.ConcurrentInterner(false);
            case "STRONG_LOOKUP" -> new WeakInternerBenchmark.ConcurrentInterner(true);
            default -> throw new IllegalArgumentException(implementation);
        };
        seeds = new String[SIZE];
        candidates = new String[SIZE];
        for (int i = 0; i < SIZE; i++) {
            seeds[i] = "seed-" + i;
            candidates[i] = new String(seeds[i].toCharArray());
            cache.intern(seeds[i]);
        }
    }

    @Benchmark
    public String internHit() {
        String result = cache.intern(candidates[index++ & (SIZE - 1)]);
        java.lang.ref.Reference.reachabilityFence(seeds);
        return result;
    }
}
