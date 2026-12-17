package org.eclipse.jdt.benchmark;

import java.lang.ref.Reference;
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
import org.openjdk.jmh.infra.ThreadParams;

@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = "--enable-preview")
@Threads(4)
public class WeakInternerConcurrencyBenchmark {
    private static final int PRIVATE_KEYS = 1_024;
    private static final int COLLIDING_KEYS = 64;

    @State(Scope.Benchmark)
    public static class SharedCache {
        @Param({"JDT", "BRANCH"})
        public String implementation;

        @Param({"HOT", "MIXED", "DISJOINT", "COLLISION"})
        public String scenario;

        WeakInternerBenchmark.Interner cache;
        String[] sharedSeeds;

        @Setup(Level.Trial)
        public void setup() {
            cache = switch (implementation) {
                case "JDT" -> new WeakInternerBenchmark.JdtInterner();
                case "BRANCH" -> new WeakInternerBenchmark.BranchInterner();
                default -> throw new IllegalArgumentException(implementation);
            };
            sharedSeeds = switch (scenario) {
                case "HOT", "MIXED" -> new String[] { new String("shared-hot") };
                case "DISJOINT" -> new String[0];
                case "COLLISION" -> collidingStrings();
                default -> throw new IllegalArgumentException(scenario);
            };
            for (String seed : sharedSeeds) {
                cache.intern(seed);
            }
        }

        private static String[] collidingStrings() {
            String[] keys = new String[COLLIDING_KEYS];
            for (int i = 0; i < keys.length; i++) {
                StringBuilder key = new StringBuilder(12);
                for (int bit = 0; bit < 6; bit++) {
                    key.append((i & (1 << bit)) == 0 ? "Aa" : "BB");
                }
                keys[i] = key.toString();
            }
            return keys;
        }
    }

    @State(Scope.Thread)
    public static class ThreadKeys {
        String[] privateSeeds;
        String[] privateCandidates;
        String[] sharedCandidates;
        int index;

        @Setup(Level.Trial)
        public void setup(SharedCache shared, ThreadParams thread) {
            sharedCandidates = new String[shared.sharedSeeds.length];
            for (int i = 0; i < sharedCandidates.length; i++) {
                sharedCandidates[i] = new String(shared.sharedSeeds[i].toCharArray());
            }

            int count = switch (shared.scenario) {
                case "MIXED", "DISJOINT" -> PRIVATE_KEYS;
                default -> 0;
            };
            privateSeeds = new String[count];
            privateCandidates = new String[count];
            for (int i = 0; i < count; i++) {
                String seed = "thread-" + thread.getThreadIndex() + "-key-" + i;
                privateSeeds[i] = seed;
                privateCandidates[i] = new String(seed.toCharArray());
                shared.cache.intern(seed);
            }
        }
    }

    @Benchmark
    public String internHit(SharedCache shared, ThreadKeys keys) {
        int index = keys.index++;
        String candidate = switch (shared.scenario) {
            case "HOT" -> keys.sharedCandidates[0];
            case "MIXED" -> (index & 1) == 0
                    ? keys.sharedCandidates[0]
                    : keys.privateCandidates[(index >>> 1) & (PRIVATE_KEYS - 1)];
            case "DISJOINT" -> keys.privateCandidates[index & (PRIVATE_KEYS - 1)];
            case "COLLISION" -> keys.sharedCandidates[index & (COLLIDING_KEYS - 1)];
            default -> throw new IllegalStateException(shared.scenario);
        };
        String result = shared.cache.intern(candidate);
        Reference.reachabilityFence(keys.privateSeeds);
        Reference.reachabilityFence(shared.sharedSeeds);
        return result;
    }
}
