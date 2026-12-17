package org.eclipse.jdt.benchmark;

import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jdt.internal.core.util.DeduplicationUtil;
import org.eclipse.jdt.internal.core.util.LegacyDeduplicationUtil;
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
import org.openjdk.jmh.infra.ThreadParams;

@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = "--enable-preview")
@Threads(4)
public class ListDeduplicationBenchmark {
    private static final int BATCH_SIZE = 512;
    private static final AtomicInteger NEXT_ITERATION = new AtomicInteger();

    interface Interner {
        String intern(String string);
        List<String> intern(List<String> list);
    }

    static Interner interner(String implementation) {
        return switch (implementation) {
            case "JDT" -> new Interner() {
                public String intern(String string) {
                    return LegacyDeduplicationUtil.intern(string);
                }
                public List<String> intern(List<String> list) {
                    return LegacyDeduplicationUtil.intern(list);
                }
            };
            case "BRANCH" -> new Interner() {
                public String intern(String string) {
                    return DeduplicationUtil.intern(string);
                }
                public List<String> intern(List<String> list) {
                    return DeduplicationUtil.intern(list);
                }
            };
            default -> throw new IllegalArgumentException(implementation);
        };
    }

    @State(Scope.Benchmark)
    public static class Shared {
        @Param({"JDT", "BRANCH"})
        public String implementation;

        @Param({"SHARED", "MIXED", "DISJOINT"})
        public String scenario;

        @Param({"1", "4", "16"})
        public int listSize;

        Interner interner;
        String prefix;
        List<String> sharedStrings;
        List<String> canonicalSharedList;

        @Setup(Level.Iteration)
        public void setup() {
            interner = interner(implementation);
            prefix = "iteration-" + NEXT_ITERATION.getAndIncrement() + "-";
            sharedStrings = new ArrayList<>(listSize);
            for (int i = 0; i < listSize; i++) {
                sharedStrings.add(interner.intern(prefix + "shared-" + i));
            }
            canonicalSharedList = interner.intern(List.copyOf(sharedStrings));
        }
    }

    @State(Scope.Thread)
    public static class Inputs {
        List<String> sharedHit;
        List<List<String>> privateHits;
        List<List<String>> canonicalPrivateLists;
        List<List<String>> misses;
        List<String> retainedStrings;
        int index;

        @Setup(Level.Iteration)
        public void setup(Shared shared, ThreadParams thread) {
            String prefix = shared.prefix + "thread-" + thread.getThreadIndex() + "-";
            sharedHit = new ArrayList<>(shared.listSize);
            for (String value : shared.sharedStrings) {
                sharedHit.add(new String(value.toCharArray()));
            }
            privateHits = new ArrayList<>(BATCH_SIZE);
            canonicalPrivateLists = new ArrayList<>(BATCH_SIZE);
            misses = new ArrayList<>(BATCH_SIZE);
            retainedStrings = new ArrayList<>();
            for (int i = 0; i < BATCH_SIZE; i++) {
                List<String> privateList = new ArrayList<>(shared.listSize);
                List<String> privateHit = new ArrayList<>(shared.listSize);
                List<String> miss = new ArrayList<>(shared.listSize);
                for (int j = 0; j < shared.listSize; j++) {
                    String privateString = shared.interner.intern(prefix + "private-" + i + "-" + j);
                    privateList.add(privateString);
                    privateHit.add(new String(privateString.toCharArray()));

                    boolean useShared = switch (shared.scenario) {
                        case "SHARED" -> j < shared.listSize - 1;
                        case "MIXED" -> j < (shared.listSize - 1) / 2;
                        case "DISJOINT" -> false;
                        default -> throw new IllegalArgumentException(shared.scenario);
                    };
                    String seed = useShared ? shared.sharedStrings.get(j)
                            : shared.interner.intern(prefix + "miss-" + i + "-" + j);
                    retainedStrings.add(seed);
                    miss.add(new String(seed.toCharArray()));
                }
                canonicalPrivateLists.add(shared.interner.intern(List.copyOf(privateList)));
                privateHits.add(privateHit);
                misses.add(miss);
            }
            index = 0;
        }
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.SECONDS)
    public List<String> listHit(Shared shared, Inputs inputs) {
        int index = inputs.index++;
        List<String> candidate = switch (shared.scenario) {
            case "SHARED" -> inputs.sharedHit;
            case "MIXED" -> (index & 1) == 0 ? inputs.sharedHit
                    : inputs.privateHits.get((index >>> 1) & (BATCH_SIZE - 1));
            case "DISJOINT" -> inputs.privateHits.get(index & (BATCH_SIZE - 1));
            default -> throw new IllegalArgumentException(shared.scenario);
        };
        List<String> result = shared.interner.intern(candidate);
        Reference.reachabilityFence(shared.canonicalSharedList);
        Reference.reachabilityFence(inputs.canonicalPrivateLists);
        return result;
    }

    @Benchmark
    @BenchmarkMode(Mode.SingleShotTime)
    @OutputTimeUnit(TimeUnit.NANOSECONDS)
    @OperationsPerInvocation(BATCH_SIZE)
    public void listMiss(Shared shared, Inputs inputs, Blackhole blackhole) {
        for (List<String> candidate : inputs.misses) {
            blackhole.consume(shared.interner.intern(candidate));
        }
        Reference.reachabilityFence(inputs.misses);
        Reference.reachabilityFence(inputs.retainedStrings);
        Reference.reachabilityFence(shared.sharedStrings);
    }
}
