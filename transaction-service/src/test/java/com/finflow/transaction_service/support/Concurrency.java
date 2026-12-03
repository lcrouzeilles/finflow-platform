package com.finflow.transaction_service.support;

import com.finflow.transaction_service.domain.account.AccountNumber;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Helpers shared by the concurrency tests. */
public final class Concurrency {

    private Concurrency() {
    }

    @FunctionalInterface
    public interface ThrowingTask {
        void run() throws Exception;
    }

    /**
     * Runs the task on {@code threads} threads released at the same moment
     * and returns each outcome: null for a success, the exception otherwise.
     */
    public static List<Throwable> concurrently(int threads, ThrowingTask task) throws Exception {
        List<ThrowingTask> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(task);
        }
        return concurrently(tasks);
    }

    /** Runs different tasks at the same moment; outcomes in task order. */
    public static List<Throwable> concurrently(List<ThrowingTask> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();
        try {
            for (ThrowingTask task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        task.run();
                        return null;
                    } catch (Throwable t) {
                        return t;
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Throwable> results = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    public static AccountNumber uniqueAccountNumber() {
        return new AccountNumber("FF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase());
    }
}
