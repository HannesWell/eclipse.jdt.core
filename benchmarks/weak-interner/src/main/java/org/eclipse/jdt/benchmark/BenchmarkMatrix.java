package org.eclipse.jdt.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.CommandLineOptions;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;

public class BenchmarkMatrix {
    private static final String SINGLE = "WeakInterner(Hit)?Benchmark\\.";
    private static final String CONCURRENT =
            "(WeakInternerConcurrencyBenchmark|ListDeduplicationBenchmark)\\.";

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--jmh")) {
            org.openjdk.jmh.Main.main(Arrays.copyOfRange(args, 1, args.length));
            return;
        }

        Path results = Path.of("benchmarks/weak-interner/target/matrix-results");
        String threads = "1,2,4,8";
        List<String> jmhArgs = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--results") || args[i].equals("--threads")) {
                if (i + 1 == args.length) {
                    throw new IllegalArgumentException("Missing value for " + args[i]);
                }
                if (args[i].equals("--results")) {
                    results = Path.of(args[++i]);
                } else {
                    threads = args[++i];
                }
            } else {
                jmhArgs.add(args[i]);
            }
        }
        List<Integer> counts = parseThreadCounts(threads);
        CommandLineOptions options = new CommandLineOptions(jmhArgs.toArray(String[]::new));
        if (options.shouldHelp()) {
            System.out.println("Matrix options: --results <directory> --threads <count,count,...>");
            System.out.println("Use --jmh before JMH arguments to run a custom benchmark.");
            options.showHelp();
            return;
        }
        if (!options.getIncludes().isEmpty() || options.getThreads().hasValue()
                || options.getThreadGroups().hasValue() || options.getResult().hasValue()
                || options.getResultFormat().hasValue() || options.getOutput().hasValue()) {
            throw new IllegalArgumentException(
                    "Matrix controls benchmark selection, threads, and result files; use --jmh for a custom run");
        }

        Files.createDirectories(results);
        List<Path> outputs = new ArrayList<>();
        outputs.add(results.resolve("single.json"));
        for (int count : counts) {
            outputs.add(results.resolve("concurrent-" + count + ".json"));
        }
        for (Path output : outputs) {
            if (Files.exists(output)) {
                throw new IllegalStateException("Result already exists: " + output);
            }
        }

        run(options, SINGLE, 1, outputs.get(0));
        for (int i = 0; i < counts.size(); i++) {
            run(options, CONCURRENT, counts.get(i), outputs.get(i + 1));
        }
    }

    private static List<Integer> parseThreadCounts(String value) {
        List<Integer> counts = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (String part : value.split(",", -1)) {
            int count;
            try {
                count = Integer.parseInt(part.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid thread count: " + part, e);
            }
            if (count < 1 || !seen.add(count)) {
                throw new IllegalArgumentException("Invalid or duplicate thread count: " + part);
            }
            counts.add(count);
        }
        return counts;
    }

    private static void run(Options parent, String include, int threads, Path result) throws Exception {
        OptionsBuilder builder = new OptionsBuilder();
        builder.parent(parent);
        builder.include(include);
        builder.threads(threads);
        builder.shouldFailOnError(true);
        builder.resultFormat(ResultFormatType.JSON);
        builder.result(result.toString());
        if (parent.getProfilers().stream().noneMatch(profiler -> profiler.getKlass().equals("gc"))) {
            builder.addProfiler("gc");
        }
        new Runner(builder.build()).run();
    }
}
