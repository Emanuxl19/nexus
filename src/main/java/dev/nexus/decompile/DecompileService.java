package dev.nexus.decompile;

import dev.nexus.infrastructure.DiagnosticLog;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs a decompiler over one class at a time and contains its failures. A decompiler is large and is fed untrusted
 * bytecode, so every class runs on a worker thread with a deadline, and any error it throws becomes a diagnostic.
 *
 * <p>A worker that passes its deadline cannot be stopped from inside the JVM. It is a daemon thread, so it ends
 * when the process does, and no further class is started after it: a runaway decompilation is never stacked on
 * another. Exhausting the heap is not contained here either.
 */
public final class DecompileService {

    /** A requested class with the bytes of itself and of its nested classes, keyed by internal name. */
    public record Request(String className, String entry, Map<String, byte[]> classFiles) {

        public Request {
            classFiles = Map.copyOf(classFiles);
        }
    }

    private final SourceDecompiler decompiler;
    private final long timeoutMillis;

    public DecompileService(SourceDecompiler decompiler, long timeoutMillis) {
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("decompile timeout must be positive");
        }
        this.decompiler = decompiler;
        this.timeoutMillis = timeoutMillis;
    }

    public List<DecompiledClass> decompile(List<Request> requests, DiagnosticLog log) {
        List<DecompiledClass> results = new ArrayList<>();
        boolean abandoned = false;
        for (Request request : requests) {
            String source = null;
            if (abandoned) {
                log.error("DECOMPILE_SKIPPED", "class " + request.className() + " was not decompiled because an"
                        + " earlier class exceeded the time limit", request.entry());
            } else {
                ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "nexus-decompile");
                    thread.setDaemon(true);
                    return thread;
                });
                Future<Map<String, String>> pending = worker.submit(() -> decompiler.decompile(request.classFiles()));
                worker.shutdown();
                try {
                    source = pending.get(timeoutMillis, TimeUnit.MILLISECONDS).get(request.className());
                    if (source == null) {
                        log.error("DECOMPILE_FAILED", "the decompiler produced no text for class "
                                + request.className(), request.entry());
                    }
                } catch (TimeoutException e) {
                    pending.cancel(true);
                    abandoned = true;
                    log.error("DECOMPILE_TIMED_OUT", "class " + request.className() + " was not decompiled within "
                            + timeoutMillis + " ms", request.entry());
                } catch (ExecutionException e) {
                    log.error("DECOMPILE_FAILED", "the decompiler failed on class " + request.className() + " ("
                            + e.getCause().getClass().getSimpleName() + ")", request.entry());
                } catch (InterruptedException e) {
                    pending.cancel(true);
                    Thread.currentThread().interrupt();
                    abandoned = true;
                    log.error("DECOMPILE_FAILED", "decompilation of class " + request.className()
                            + " was interrupted", request.entry());
                }
            }
            results.add(new DecompiledClass(request.className(), request.entry(), source));
        }
        return results;
    }
}
