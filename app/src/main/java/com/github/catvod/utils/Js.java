package com.github.catvod.utils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

public final class Js implements AutoCloseable {

    /** js.eval 单次执行的超时上限：解密/加签脚本通常 <1s，5s 兜底防死循环。 */
    private static final long EVAL_TIMEOUT_MS = 5_000L;

    private final Set<CompletableFuture<String>> pending = new HashSet<>();
    private boolean closed;

    public String eval(String source) throws Exception {
        return eval(source, "{}");
    }

    public String eval(String source, String options) throws Exception {
        CompletableFuture<String> result = evalAsync(source, options);
        try {
            return result.get();
        } catch (InterruptedException error) {
            result.cancel(true);
            Thread.currentThread().interrupt();
            throw error;
        } catch (ExecutionException error) {
            if (error.getCause() instanceof Exception cause) throw cause;
            if (error.getCause() instanceof Error cause) throw cause;
            throw new IllegalStateException(error.getCause());
        }
    }

    public synchronized CompletableFuture<String> evalAsync(String source, String options) {
        if (closed) throw new IllegalStateException("Script owner closed");
        // jar spider 的 js.eval 用 Rhino 纯净执行（复用 libs.rhino，无需 QuickJS native 库）。
        // 后台线程执行，5 秒超时兜底，避免脚本死循环阻塞调用方。
        CompletableFuture<String> result = Task.submit(() -> evalWithRhino(source), EVAL_TIMEOUT_MS);
        pending.add(result);
        result.whenComplete((value, error) -> release(result));
        return result;
    }

    /** 用 Rhino 解释执行 source，返回最后表达式的字符串值；空/异常按空串兜底。 */
    private static String evalWithRhino(String source) {
        org.mozilla.javascript.Context cx = org.mozilla.javascript.Context.enter();
        try {
            cx.setOptimizationLevel(-1); // Android 无 JIT 类，必须解释执行
            cx.setLanguageVersion(org.mozilla.javascript.Context.VERSION_ES6);
            org.mozilla.javascript.Scriptable scope = cx.initStandardObjects();
            Object value = cx.evaluateString(scope, source, "js-eval", 1, null);
            if (value == null || value == org.mozilla.javascript.Scriptable.NOT_FOUND) return "";
            return org.mozilla.javascript.Context.toString(value);
        } catch (Throwable t) {
            return "";
        } finally {
            org.mozilla.javascript.Context.exit();
        }
    }

    private synchronized void release(CompletableFuture<String> result) {
        pending.remove(result);
    }

    @Override
    public void close() {
        List<CompletableFuture<String>> active;
        synchronized (this) {
            if (closed) return;
            closed = true;
            active = new ArrayList<>(pending);
            pending.clear();
        }
        for (CompletableFuture<String> result : active) result.cancel(true);
    }
}
