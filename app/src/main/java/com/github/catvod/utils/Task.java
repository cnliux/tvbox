package com.github.catvod.utils;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class Task {

    private static final ExecutorService executor = Executors.newFixedThreadPool(5);
    private static final ExecutorService largeExecutor = Executors.newFixedThreadPool(20);
    private static final ExecutorService serialExecutor = Executors.newSingleThreadExecutor();
    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    public static ExecutorService executor() {
        return executor;
    }

    public static ExecutorService largeExecutor() {
        return largeExecutor;
    }

    public static ScheduledExecutorService scheduler() {
        return scheduler;
    }

    public static <T> CompletableFuture<T> failedFuture(Throwable error) {
        CompletableFuture<T> result = new CompletableFuture<>();
        result.completeExceptionally(error);
        return result;
    }

    public static Future<?> submit(Runnable task) {
        return executor.submit(task);
    }

    public static <T> CompletableFuture<T> submit(Callable<T> callable, long timeoutMillis) {
        CompletableFuture<T> result = new CompletableFuture<>();
        executor.execute(() -> {
            try {
                result.complete(callable.call());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        if (timeoutMillis > 0) scheduler.schedule(() -> result.completeExceptionally(new TimeoutException("Task exceeded " + timeoutMillis + " ms")), timeoutMillis, TimeUnit.MILLISECONDS);
        return result;
    }

    public static Future<?> submitLarge(Runnable task) {
        return largeExecutor.submit(task);
    }

    public static void execute(Runnable task) {
        executor.execute(task);
    }

    public static void executeSerial(Runnable task) {
        serialExecutor.execute(task);
    }

    public static void schedule(Runnable task, long delay, TimeUnit unit) {
        scheduler.schedule(task, delay, unit);
    }
}
