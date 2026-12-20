# Weak interner microbenchmark

This standalone JMH project compares:

* `JDT`: the pre-change JDT `WeakHashSet`, synchronized as in `DeduplicationUtil`.
  The source snapshot is copied unchanged from parent commit `e530533`.
* `BRANCH`: the branch's actual `WeakConcurrentCache` with the same initial
  size as the string cache in `DeduplicationUtil`.

The branch cache performs bounded queue cleanup on each call.

Run with [JDK 28 EA](https://jdk.java.net/28/) and Maven. Set `JAVA_HOME`
and `PATH` to that JDK for both compilation and execution:

```sh
mvn -f benchmarks/weak-interner/pom.xml clean package
java --enable-preview -jar benchmarks/weak-interner/target/benchmarks.jar -prof gc
```

To compare both implementations across all scenarios, run:

```sh
bash benchmarks/weak-interner/run-matrix.sh
```

This runs the single-thread interner benchmarks and the concurrency and list
benchmarks at 1, 2, 4 and 8 threads, including every implementation and
parameter combination. JSON results go to `benchmarks/weak-interner/target/matrix-results/`
as `single.json` and `concurrent-<threads>.json`; existing results are not
overwritten. The full matrix can take a long time. Pass a different results
directory as the first argument. Set `THREAD_COUNTS="1 4 8"` to choose other
positive thread counts. Optional
additional arguments after the results directory are passed to JMH (for
example, `-wi 1 -i 1 -w 100ms -r 100ms -f 1` for a smoke run).

The build enables preview features and the benchmarks append `--enable-preview`
to JMH forked JVMs. The launcher also needs the flag; use JDK 28 for both the
launcher and forks. This enables preview features but does not add a value-type
lookup implementation.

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
  java --enable-preview -jar benchmarks/weak-interner/target/benchmarks.jar \
    WeakInternerConcurrencyBenchmark -t "$threads" -prof gc
done
```

Throughput is the **aggregate** operations per second across all threads, not
per-thread latency. Compare implementations within the same scenario and thread
count. Higher throughput is better; `gc.alloc.rate.norm` reports bytes per
operation. The number of private cache entries increases with thread count, so
these comparisons combine concurrency and working-set effects.

`ListDeduplicationBenchmark` measures `DeduplicationUtil.intern(List<String>)`
using the branch's actual source and a copy of the pre-change implementation
from `e530533` (renamed `LegacyDeduplicationUtil`). The project provides
minimal benchmark-only stand-ins for `JavaElement` and the unused character
array cache so these classes can be compiled without the Eclipse runtime. The
stand-ins must not be used to benchmark character-array operations.

The list benchmark has a shared cache and runs with four threads by default;
override with `-t 1`, `-t 2`, `-t 8`, etc. List lengths are 1, 4 and 16:

* `listHit` measures throughput for already-interned equal lists. `SHARED`
  uses one shared list, `DISJOINT` uses thread-private lists, and `MIXED`
  alternates shared and private lists.
* `listMiss` measures a single batch of 512 distinct, nonempty lists per
  thread per iteration; these lists are not inserted during setup. Their
  equal canonical strings are pre-interned and kept alive; the candidate
  strings are distinct instances. `SHARED` uses shared strings except
  for the last, unique element, `MIXED` uses roughly half shared strings, and
  `DISJOINT` uses only thread-private strings. With length 1, misses must use
  unique strings, so these miss scenarios coincide.

The miss batch uses single-shot time, reported as nanoseconds per list per
thread; it is not aggregate throughput. Input construction and cache seeding
occur outside the timing measurement. The GC profiler includes iteration setup,
so do not interpret its miss `B/op` as allocation per list operation. Setup
can also contribute to hit `B/op`; longer hit iterations reduce its relative
impact. Each iteration uses fresh keys; weak entries from earlier iterations
may still be present until garbage-collected, and cleanup can affect results.
These are string-hit/list-miss workloads; they do not measure lists containing
new strings or nulls.

```sh
for threads in 1 4 8; do
  java --enable-preview -jar benchmarks/weak-interner/target/benchmarks.jar \
    ListDeduplicationBenchmark -t "$threads" -prof gc
done
```

The benchmark uses strings, not JDT's specialized `char[]` set or the list
interning of arrays. It doesn't measure background cleanup or full JDT workloads.
Single-shot iterations can include effects of table growth and JIT
compilation; use the default warmup/forks and inspect confidence intervals.

To check the implementations' canonicalization, including hash collisions and
resizing, after building run:

```sh
java --enable-preview -cp benchmarks/weak-interner/target/classes:benchmarks/weak-interner/target/test-classes \
  org.eclipse.jdt.benchmark.WeakInternerCheck
java --enable-preview -cp benchmarks/weak-interner/target/benchmarks.jar:benchmarks/weak-interner/target/test-classes \
  org.eclipse.jdt.benchmark.ListDeduplicationCheck
```
