package org.eclipse.jdt.benchmark;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.openjdk.jmh.infra.ThreadParams;

public class ListDeduplicationCheck {
    public static void main(String[] args) {
        var benchmark = new ListDeduplicationBenchmark();
        List<Object> liveInputs = new ArrayList<>();
        for (String implementation : new String[] {"JDT", "BRANCH"}) {
            for (String scenario : new String[] {"SHARED", "MIXED", "DISJOINT"}) {
                for (int listSize : new int[] {1, 4, 16}) {
                    var shared = new ListDeduplicationBenchmark.Shared();
                    shared.implementation = implementation;
                    shared.scenario = scenario;
                    shared.listSize = listSize;
                    shared.setup();
                    var first = inputs(shared, 0);
                    var second = inputs(shared, 1);
                    liveInputs.add(shared);
                    liveInputs.add(first);
                    liveInputs.add(second);
                    for (int i = 0; i < 10; i++) {
                        List<String> a = benchmark.listHit(shared, first);
                        List<String> b = benchmark.listHit(shared, second);
                        boolean shouldShare = scenario.equals("SHARED")
                                || (scenario.equals("MIXED") && (i & 1) == 0);
                        if ((a == b) != shouldShare) {
                            throw new AssertionError(implementation + " " + scenario + " hit");
                        }
                        java.lang.ref.Reference.reachabilityFence(liveInputs);
                    }
                    Set<List<String>> distinct = new HashSet<>();
                    List<List<String>> retained = new ArrayList<>();
                    for (var inputs : List.of(first, second)) {
                        for (List<String> candidate : inputs.misses) {
                            if (!distinct.add(candidate)) {
                                throw new AssertionError("Duplicate miss");
                            }
                            List<String> canonical = shared.interner.intern(candidate);
                            if (canonical == candidate || shared.interner.intern(candidate) != canonical) {
                                throw new AssertionError(implementation + " " + scenario + " miss");
                            }
                            for (int i = 0; i < candidate.size(); i++) {
                                if (canonical.get(i) == candidate.get(i)
                                        || canonical.get(i) != shared.interner.intern(candidate.get(i))) {
                                    throw new AssertionError("String was not pre-interned: " + implementation + " "
                                            + scenario + " size " + listSize + " element " + i
                                            + " candidate=" + (canonical.get(i) == candidate.get(i)));
                                }
                            }
                            retained.add(canonical);
                        }
                    }
                    java.lang.ref.Reference.reachabilityFence(retained);
                }
            }
        }
    }

    private static ListDeduplicationBenchmark.Inputs inputs(
            ListDeduplicationBenchmark.Shared shared, int thread) {
        var inputs = new ListDeduplicationBenchmark.Inputs();
        inputs.setup(shared, new ThreadParams(thread, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        return inputs;
    }
}
