#!/usr/bin/env bash
set -euo pipefail

benchmark_dir="$(cd -- "$(dirname -- "$0")" && pwd)"
jar="$benchmark_dir/target/benchmarks.jar"
results_dir="${1:-$benchmark_dir/target/matrix-results}"
if (($# > 0)); then
    shift
fi

if [[ ! -f "$jar" ]]; then
    echo "Build the benchmark first: mvn -f $benchmark_dir/pom.xml clean package" >&2
    exit 1
fi

read -r -a thread_counts <<< "${THREAD_COUNTS:-1 2 4 8}"
declare -A seen_counts
for threads in "${thread_counts[@]}"; do
    if [[ ! "$threads" =~ ^[1-9][0-9]*$ ]]; then
        echo "Invalid thread count: $threads" >&2
        exit 1
    fi
    if [[ -v "seen_counts[$threads]" ]]; then
        echo "Duplicate thread count: $threads" >&2
        exit 1
    fi
    seen_counts["$threads"]=1
done

mkdir -p -- "$results_dir"
for name in single "${thread_counts[@]/#/concurrent-}"; do
    if [[ -e "$results_dir/$name.json" ]]; then
        echo "Result already exists: $results_dir/$name.json" >&2
        exit 1
    fi
done

java --enable-preview -jar "$jar" 'WeakInterner(Hit)?Benchmark\.' \
    -t 1 -prof gc -foe true -rf json -rff "$results_dir/single.json" "$@"

for threads in "${thread_counts[@]}"; do
    java --enable-preview -jar "$jar" '(WeakInternerConcurrencyBenchmark|ListDeduplicationBenchmark)\.' \
        -t "$threads" -prof gc -foe true -rf json -rff "$results_dir/concurrent-$threads.json" "$@"
done
