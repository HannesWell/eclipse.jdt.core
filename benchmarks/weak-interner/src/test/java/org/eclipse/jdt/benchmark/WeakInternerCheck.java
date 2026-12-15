package org.eclipse.jdt.benchmark;

public class WeakInternerCheck {
    public static void main(String[] args) {
        check(new WeakInternerBenchmark.JdtInterner());
        check(new WeakInternerBenchmark.BranchInterner());
        check(new WeakInternerBenchmark.ConcurrentInterner(false));
        check(new WeakInternerBenchmark.ConcurrentInterner(true));
    }

    private static void check(WeakInternerBenchmark.Interner cache) {
        String first = new String("Aa");
        String collision = new String("BB");
        if (first.hashCode() != collision.hashCode()) {
            throw new AssertionError("Expected hash collision");
        }
        same(first, cache.intern(first));
        same(collision, cache.intern(collision));
        same(first, cache.intern(new String(first)));
        same(collision, cache.intern(new String(collision)));

        String[] retained = new String[10_000];
        for (int i = 0; i < retained.length; i++) {
            retained[i] = "value-" + i;
            same(retained[i], cache.intern(retained[i]));
        }
        for (String value : retained) {
            same(value, cache.intern(new String(value)));
        }
        java.lang.ref.Reference.reachabilityFence(retained);
    }

    private static void same(Object expected, Object actual) {
        if (expected != actual) {
            throw new AssertionError("Wrong canonical instance");
        }
    }
}
