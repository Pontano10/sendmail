package es.construk.sendmail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionService;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;

/**
 * Thread-safe client when its transport and attachment sources are thread-safe.
 * The caller owns a supplied executor. Batch sends use a bounded, temporary pool.
 */
public class DefaultEmailClient implements EmailClient {
    private final MailTransport transport;
    private final Executor executor;
    private final ExecutorService ownedExecutor;

    /** Creates a client with an owned bounded pool for blocking SMTP work.
     * @param transport mail transport */
    public DefaultEmailClient(MailTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
        int workers = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        ThreadPoolExecutor pool = new ThreadPoolExecutor(workers, workers, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(256), runnable -> {
                    Thread thread = new Thread(runnable, "sendmail-async");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);
        this.executor = pool;
        this.ownedExecutor = pool;
    }

    /** @param transport mail transport
     * @param executor caller-owned executor, preferably dedicated to blocking I/O */
    public DefaultEmailClient(MailTransport transport, Executor executor) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.ownedExecutor = null;
    }

    @Override
    public EmailResult send(EmailRequest request) {
        validateRequest(request);
        try {
            EmailResult result = transport.send(request);
            return result == null ? EmailResult.failure("Transport returned null result") : result;
        } catch (RuntimeException failure) {
            return EmailResult.failure("Transport failed: " + failure.getMessage(), failure);
        }
    }

    @Override
    public CompletionStage<EmailResult> sendAsync(EmailRequest request) {
        try { return CompletableFuture.supplyAsync(() -> send(request), executor); }
        catch (java.util.concurrent.RejectedExecutionException rejected) {
            CompletableFuture<EmailResult> future = new CompletableFuture<>();
            future.completeExceptionally(rejected);
            return future;
        }
    }

    /** Shuts down only the internally owned async pool; supplied executors remain caller-owned. */
    @Override
    public void close() {
        if (ownedExecutor != null) ownedExecutor.shutdown();
    }

    /**
     * Returns one result per request in input order. Fail-fast stops scheduling
     * new requests; already running sends finish and retain their actual result.
     * Interruption cancels outstanding tasks and preserves the interrupt flag.
     */
    @Override
    public List<EmailResult> sendBatch(List<EmailRequest> requests, BatchOptions options) {
        if (requests == null) throw new EmailValidationException("Requests list is required");
        List<EmailRequest> snapshot = new ArrayList<>(requests);
        for (EmailRequest request : snapshot) validateRequest(request);
        if (snapshot.isEmpty()) return new ArrayList<>();
        BatchOptions effective = options == null ? BatchOptions.defaults() : options;
        int workers = Math.min(effective.getParallelism(), snapshot.size());
        EmailResult[] results = new EmailResult[snapshot.size()];
        if (Thread.currentThread().isInterrupted()) {
            Arrays.fill(results, EmailResult.failure("BATCH_ABORTED"));
            return new ArrayList<>(Arrays.asList(results));
        }
        if (workers == 1) {
            boolean aborted = false;
            for (int i = 0; i < snapshot.size(); i++) {
                if (Thread.currentThread().isInterrupted()) aborted = true;
                results[i] = aborted ? EmailResult.failure("BATCH_ABORTED") : send(snapshot.get(i));
                if (effective.isFailFast() && !results[i].isSuccess()) aborted = true;
            }
            return new ArrayList<>(Arrays.asList(results));
        }

        ExecutorService service = Executors.newFixedThreadPool(workers);
        CompletionService<IndexedResult> completion = new ExecutorCompletionService<>(service);
        List<Future<IndexedResult>> futures = new ArrayList<>();
        int next = 0;
        int running = 0;
        boolean aborted = false;
        try {
            while (next < snapshot.size() && running < workers) {
                futures.add(submit(completion, snapshot, next++));
                running++;
            }
            while (running > 0) {
                IndexedResult completed = completion.take().get();
                running--;
                results[completed.index] = completed.result;
                if (effective.isFailFast() && !completed.result.isSuccess()) aborted = true;
                if (!aborted && next < snapshot.size()) {
                    futures.add(submit(completion, snapshot, next++));
                    running++;
                }
            }
        } catch (InterruptedException failure) {
            for (Future<IndexedResult> future : futures) future.cancel(true);
            Thread.currentThread().interrupt();
            for (int i = 0; i < next; i++) {
                if (results[i] == null) results[i] = EmailResult.failure("BATCH_INTERRUPTED", failure);
            }
        } catch (ExecutionException failure) {
            // send() contains ordinary transport failures; retain unexpected task errors.
            throw new EmailException("Batch task failed", failure.getCause());
        } finally {
            service.shutdownNow();
        }
        for (int i = 0; i < results.length; i++) {
            if (results[i] == null) results[i] = EmailResult.failure("BATCH_ABORTED");
        }
        return new ArrayList<>(Arrays.asList(results));
    }

    private Future<IndexedResult> submit(CompletionService<IndexedResult> completion,
                                         List<EmailRequest> requests, int index) {
        return completion.submit(() -> new IndexedResult(index, send(requests.get(index))));
    }

    private static void validateRequest(EmailRequest request) {
        if (request == null) throw new EmailValidationException("EmailRequest is required");
        if (request.getTo().isEmpty() && request.getCc().isEmpty() && request.getBcc().isEmpty()) {
            throw new EmailValidationException("At least one recipient is required (to, cc, or bcc)");
        }
    }

    private static final class IndexedResult {
        private final int index;
        private final EmailResult result;
        private IndexedResult(int index, EmailResult result) {
            this.index = index;
            this.result = result;
        }
    }
}
