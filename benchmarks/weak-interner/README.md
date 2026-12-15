# Weak interner microbenchmark

This standalone JMH project compares:

* `JDT`: the pre-change JDT `WeakHashSet`, synchronized as in `DeduplicationUtil`.
  The source snapshot is copied unchanged from parent commit `e530533`.
* `BRANCH`: the branch's actual `WeakConcurrentCache` with the same initial
  size as the string cache in `DeduplicationUtil`.

The branch cache performs bounded queue cleanup on each call.

Run with JDK 25 and Maven:

```sh
mvn -f benchmarks/weak-interner/pom.xml clean package
java -jar benchmarks/weak-interner/target/benchmarks.jar -prof gc
```

The following benchmarks run one thread and report nanoseconds per operation.
`WeakInternerBenchmark` prepares a fresh cache for each single-shot iteration,
seeds it with 32,768 strings, then executes 32,768 shuffled operations with 0%,
50%, or 100% hits. Every miss is unique. The GC profiler includes iteration
setup, so its allocation numbers **must not** be interpreted as per-operation
allocation for that benchmark.

`WeakInternerHitBenchmark` measures steady-state hits in an already populated
cache. Its trial setup is outside the GC profiler's measurement intervals, so
use its `gc.alloc.rate.norm` to compare hit-path allocations. Seeds and
candidates remain strongly reachable in both benchmarks; they **do not** cover
collection or cleanup of entries.

`WeakInternerConcurrencyBenchmark` reports aggregate throughput for one shared
cache across multiple threads. It measures steady-state hits in four scenarios:

* `HOT`: all threads repeatedly access the same key.
* `MIXED`: each thread alternates between that shared key and 1,024 private keys.
* `DISJOINT`: each thread cycles through its own 1,024 keys.
* `COLLISION`: all threads access the same 64 unequal keys with identical
  `String.hashCode()` values.

Seeds are inserted before measurement and kept strongly reachable. Candidates
are preconstructed per thread, so the benchmark excludes candidate creation,
misses, GC-driven eviction and cleanup. Operations in a scenario use the same
cache even when keys are disjoint. The default is four threads; compare thread
counts explicitly, for example:

```sh
for threads in 1 2 4 8; do
  java -jar benchmarks/weak-interner/target/benchmarks.jar \
    WeakInternerConcurrencyBenchmark -t "$threads" -prof gc
done
```

Throughput is the **aggregate** operations per second across all threads, not
per-thread latency. Compare implementations within the same scenario and thread
count. Higher throughput is better; `gc.alloc.rate.norm` reports bytes per
operation. The number of private cache entries increases with thread count, so
these comparisons combine concurrency and working-set effects.

The benchmark uses strings, not JDT's specialized `char[]` set or the list
interning path. It doesn't measure background cleanup or full JDT workloads.
Single-shot iterations can include effects of table growth and JIT
compilation; use the default warmup/forks and inspect confidence intervals.

To check the implementations' canonicalization, including hash collisions and
resizing, after building run:

```sh
java -cp benchmarks/weak-interner/target/classes:benchmarks/weak-interner/target/test-classes \
  org.eclipse.jdt.benchmark.WeakInternerCheck
```
