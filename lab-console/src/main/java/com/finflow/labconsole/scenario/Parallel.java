package com.finflow.labconsole.scenario;

import com.finflow.labconsole.client.ApiCall;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Fires several API calls at the same instant, the way the guide's races need. */
public final class Parallel {

    private Parallel() {
    }

    public static List<ApiCall> run(List<Supplier<ApiCall>> calls) throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<ApiCall>> futures = new ArrayList<>();
            for (Supplier<ApiCall> call : calls) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return call.get();
                }));
            }
            start.countDown();
            List<ApiCall> results = new ArrayList<>();
            for (Future<ApiCall> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    public static long count(List<ApiCall> calls, int status) {
        return calls.stream().filter(c -> c.status() == status).count();
    }

    /** "201 x1, 422 x9" */
    public static String summary(List<ApiCall> calls) {
        return calls.stream()
                .collect(Collectors.groupingBy(ApiCall::outcome, TreeMap::new,
                        Collectors.counting()))
                .entrySet().stream()
                .map(e -> e.getKey() + " x" + e.getValue())
                .collect(Collectors.joining(", "));
    }
}
