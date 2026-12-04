package com.solaraith.backend.service;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

final class ContractGenerationBudget {
    static final int MAX_ENDPOINTS = 12;
    static final int MAX_CALLS = (MAX_ENDPOINTS + 3) * 2;
    private static final Duration MAX_RUNTIME = Duration.ofMinutes(12);
    private static final Duration MAX_CALL_RUNTIME = Duration.ofSeconds(90);

    private final long deadline = System.nanoTime() + MAX_RUNTIME.toNanos();
    private int calls;

    <T> T call(Supplier<T> supplier) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0 || calls >= MAX_CALLS) throw new Exhausted("Contract generation budget exhausted.");
        calls++;
        var task = new FutureTask<>(supplier::get);
        Thread.ofVirtual().name("contract-generation").start(task);
        try {
            return task.get(Math.min(remaining, MAX_CALL_RUNTIME.toNanos()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            task.cancel(true);
            throw new Exhausted("Contract generation reached its request or total runtime limit.");
        } catch (InterruptedException exception) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new Exhausted("Contract generation was interrupted.");
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) throw runtime;
            if (exception.getCause() instanceof Error error) throw error;
            throw new IllegalStateException("Contract generation call failed.", exception.getCause());
        }
    }

    static final class Exhausted extends RuntimeException {
        Exhausted(String reason) {
            super(reason);
        }
    }
}
