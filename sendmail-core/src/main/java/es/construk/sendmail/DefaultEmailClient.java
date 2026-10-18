package es.construk.sendmail;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Thread-safe client when its transport and attachment sources are thread-safe.
 * The caller owns a supplied executor, which then runs both async sends and
 * batch workers. Without one, async sends use a bounded owned pool and each
 * batch uses a temporary pool. Waits between asynchronous retries run on an
 * internal timer, so no worker thread sleeps; a circuit breaker stops calling
 * a server that keeps failing (see {@link CircuitBreakerPolicy}).
 */
public class DefaultEmailClient implements EmailClient {
    /** Error message of results refused locally because the circuit breaker is open. */
    public static final String CIRCUIT_OPEN = "CIRCUIT_OPEN";
    private static final int DEFAULT_WORKERS = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
    private final MailTransport transport;
    private final Executor executor;
    private final ExecutorService ownedExecutor;
    private final RetryPolicy retryPolicy;
    private final CircuitBreakerPolicy circuitBreakerPolicy;
    private final Circuit circuit;
    private final ScheduledThreadPoolExecutor retryTimer;
    /** Async sends waiting for a retry, with the result to report if the client closes first. */
    private final ConcurrentHashMap<CompletableFuture<EmailResult>, EmailResult> waitingRetries =
            new ConcurrentHashMap<>();
    private volatile boolean closed;

    /** Creates a client with an owned bounded pool for blocking SMTP work and
     * {@link RetryPolicy#defaults()}.
     * @param transport mail transport */
    public DefaultEmailClient(MailTransport transport) {
        this(builder(transport));
    }

    /** Creates a client with {@link RetryPolicy#defaults()}.
     * @param transport mail transport
     * @param executor caller-owned executor, preferably dedicated to blocking I/O */
    public DefaultEmailClient(MailTransport transport, Executor executor) {
        this(builder(transport).executor(executor));
    }

    private DefaultEmailClient(Builder builder) {
        this.transport = builder.transport;
        this.retryPolicy = builder.retryPolicy;
        this.circuitBreakerPolicy = builder.circuitBreakerPolicy;
        this.circuit = new Circuit(builder.circuitBreakerPolicy);
        this.retryTimer = new ScheduledThreadPoolExecutor(1, threads("sendmail-retry"));
        this.retryTimer.setRemoveOnCancelPolicy(true);
        if (builder.executor != null) {
            this.executor = builder.executor;
            this.ownedExecutor = null;
        } else {
            ThreadPoolExecutor pool = new ThreadPoolExecutor(DEFAULT_WORKERS, DEFAULT_WORKERS, 30, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(256), threads("sendmail-async"), new ThreadPoolExecutor.AbortPolicy());
            pool.allowCoreThreadTimeOut(true);
            this.executor = pool;
            this.ownedExecutor = pool;
        }
    }

    /**
     * @param transport mail transport
     * @return builder for a client with optional executor and retry policy
     */
    public static Builder builder(MailTransport transport) {
        return new Builder(transport);
    }

    /** @return retry rules applied to every request */
    public RetryPolicy getRetryPolicy() {
        return retryPolicy;
    }

    /** @return circuit-breaker rules shared by every send of this client */
    public CircuitBreakerPolicy getCircuitBreakerPolicy() {
        return circuitBreakerPolicy;
    }

    /** @return true while sends are refused with {@link #CIRCUIT_OPEN}, for example for a health check */
    public boolean isCircuitOpen() {
        return circuit.isOpen();
    }

    @Override
    public EmailResult send(EmailRequest request) {
        validateRequest(request);
        return deliver(transport::send, request);
    }

    /**
     * Runs each attempt on the executor and waits between attempts on an
     * internal timer, so a retrying request holds no thread while it waits.
     * Cancelling the returned future or closing the client stops further retries.
     */
    @Override
    public CompletionStage<EmailResult> sendAsync(EmailRequest request) {
        CompletableFuture<EmailResult> future = new CompletableFuture<>();
        submitAttempt(request, 1, null, future);
        return future;
    }

    /**
     * Shuts down the internally owned async pool and the retry timer. Accepted
     * attempts continue; async sends waiting for a retry complete at once with
     * their last result. Supplied executors remain caller-owned.
     */
    @Override
    public void close() {
        closed = true;
        retryTimer.shutdownNow();
        for (CompletableFuture<EmailResult> waiting : waitingRetries.keySet()) {
            EmailResult last = waitingRetries.remove(waiting);
            if (last != null) waiting.complete(last);
        }
        if (ownedExecutor != null) ownedExecutor.shutdown();
    }

    private void submitAttempt(EmailRequest request, int attemptNumber, EmailResult previous,
                               CompletableFuture<EmailResult> future) {
        try {
            executor.execute(() -> runAttempt(request, attemptNumber, future));
        } catch (RejectedExecutionException rejected) {
            if (previous == null) future.completeExceptionally(rejected);
            else future.complete(previous);
        }
    }

    private void runAttempt(EmailRequest request, int attemptNumber, CompletableFuture<EmailResult> future) {
        if (future.isDone()) return;
        try {
            if (attemptNumber == 1) validateRequest(request);
            EmailResult result = attempt(transport::send, request);
            if (closed || attemptNumber >= retryPolicy.getMaxAttempts() || !retryPolicy.shouldRetry(result)) {
                future.complete(result);
                return;
            }
            long delay = retryPolicy.delayMs(attemptNumber, ThreadLocalRandom.current().nextDouble());
            waitingRetries.put(future, result);
            // A cancellation while waiting drops the scheduled retry.
            future.whenComplete((value, failure) -> waitingRetries.remove(future));
            try {
                retryTimer.schedule(() -> {
                    if (waitingRetries.remove(future) != null) {
                        submitAttempt(request, attemptNumber + 1, result, future);
                    }
                }, delay, TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException closing) {
                if (waitingRetries.remove(future) != null) future.complete(result);
            }
        } catch (RuntimeException | Error failure) {
            future.completeExceptionally(failure);
        }
    }

    /**
     * Returns one result per request in input order. Each worker opens one
     * transport session, so connections are reused within the batch. Fail-fast
     * stops scheduling new requests; already running sends finish and retain
     * their actual result. Interruption cancels outstanding work and preserves
     * the interrupt flag.
     */
    @Override
    public List<EmailResult> sendBatch(List<EmailRequest> requests, BatchOptions options) {
        if (requests == null) throw new EmailValidationException("Requests list is required");
        List<EmailRequest> snapshot = new ArrayList<>(requests);
        for (EmailRequest request : snapshot) validateRequest(request);
        if (snapshot.isEmpty()) return new ArrayList<>();
        BatchOptions effective = options == null ? BatchOptions.defaults() : options;
        Batch batch = new Batch(snapshot, effective.isFailFast());
        if (Thread.currentThread().isInterrupted()) return batch.results(null);
        int helpers = Math.min(effective.getParallelism(), snapshot.size()) - 1;
        ExecutorService temporary = ownedExecutor == null || helpers == 0 ? null
                : Executors.newFixedThreadPool(helpers, threads("sendmail-batch"));
        Executor target = temporary == null ? executor : temporary;
        List<FutureTask<Void>> tasks = new ArrayList<>();
        try {
            for (int i = 0; i < helpers; i++) {
                FutureTask<Void> task = new FutureTask<>(batch::helperWork, null);
                try { target.execute(task); }
                catch (RejectedExecutionException saturated) { break; }
                tasks.add(task);
            }
            // The caller works too, so the batch completes even if helpers never start
            // (for example when the caller runs inside the same saturated executor).
            batch.work();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Batch interrupted");
            batch.awaitHelpers();
            Throwable failure = batch.helperFailure();
            // send() contains ordinary transport failures; retain unexpected task errors.
            if (failure != null) throw new EmailException("Batch task failed", failure);
            return batch.results(null);
        } catch (InterruptedException interruption) {
            batch.abort();
            List<EmailResult> results = batch.results(interruption);
            for (FutureTask<Void> task : tasks) task.cancel(true);
            Thread.currentThread().interrupt();
            return results;
        } catch (RuntimeException | Error failure) {
            batch.abort();
            for (FutureTask<Void> task : tasks) task.cancel(true);
            throw failure;
        } finally {
            if (temporary != null) temporary.shutdownNow();
        }
    }

    private EmailResult deliver(MailSession session, EmailRequest request) {
        EmailResult result = attempt(session, request);
        for (int retry = 1; retry < retryPolicy.getMaxAttempts() && retryPolicy.shouldRetry(result); retry++) {
            if (!pause(retryPolicy.delayMs(retry, ThreadLocalRandom.current().nextDouble()))) break;
            result = attempt(session, request);
        }
        return result;
    }

    /** One attempt, refused locally while the circuit is open; never retried in that case. */
    private EmailResult attempt(MailSession session, EmailRequest request) {
        if (!circuit.allowAttempt()) {
            return EmailResult.failure(CIRCUIT_OPEN);
        }
        EmailResult result;
        try {
            result = session.send(request);
            if (result == null) result = EmailResult.failure("Transport returned null result");
        } catch (RuntimeException failure) {
            result = EmailResult.failure("Transport failed: " + failure.getMessage(), failure);
        } catch (Error failure) {
            // Without this, a trial attempt that throws would keep the circuit open forever.
            circuit.abandonTrial();
            throw failure;
        }
        circuit.record(result);
        return result;
    }

    private static boolean pause(long millis) {
        if (Thread.currentThread().isInterrupted()) return false;
        if (millis <= 0) return true;
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void validateRequest(EmailRequest request) {
        if (request == null) throw new EmailValidationException("EmailRequest is required");
    }

    private static ThreadFactory threads(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /** Shared state of one batch; workers claim the next pending request until none remain. */
    private final class Batch {
        private final List<EmailRequest> requests;
        private final boolean failFast;
        private final AtomicInteger next = new AtomicInteger();
        private final AtomicIntegerArray started;
        private final AtomicReferenceArray<EmailResult> results;
        private volatile boolean aborted;
        private int runningHelpers;
        private Throwable helperFailure;

        private Batch(List<EmailRequest> requests, boolean failFast) {
            this.requests = requests;
            this.failFast = failFast;
            this.started = new AtomicIntegerArray(requests.size());
            this.results = new AtomicReferenceArray<>(requests.size());
        }

        void work() {
            MailSession session = null;
            try {
                while (!aborted && !Thread.currentThread().isInterrupted()) {
                    int index = next.getAndIncrement();
                    if (index >= requests.size()) return;
                    started.set(index, 1);
                    EmailResult result;
                    try {
                        if (session == null) session = transport.openSession();
                        result = deliver(session, requests.get(index));
                    } catch (RuntimeException failure) {
                        result = EmailResult.failure("Transport session failed: " + failure.getMessage(), failure);
                    }
                    results.compareAndSet(index, null, result);
                    if (failFast && !result.isSuccess()) aborted = true;
                }
            } finally {
                if (session != null) {
                    try { session.close(); }
                    catch (RuntimeException ignored) { /* accepted mail stays accepted */ }
                }
            }
        }

        void helperWork() {
            synchronized (this) { runningHelpers++; }
            try {
                work();
            } catch (Throwable failure) {
                aborted = true;
                synchronized (this) { if (helperFailure == null) helperFailure = failure; }
            } finally {
                synchronized (this) {
                    runningHelpers--;
                    notifyAll();
                }
            }
        }

        /** Helpers that never started cannot claim work once the caller has drained the queue. */
        synchronized void awaitHelpers() throws InterruptedException {
            while (runningHelpers > 0) wait();
        }

        synchronized Throwable helperFailure() {
            return helperFailure;
        }

        void abort() {
            aborted = true;
        }

        /** Fills unfinished slots; the first result recorded for a slot wins. */
        List<EmailResult> results(InterruptedException interruption) {
            List<EmailResult> ordered = new ArrayList<>(requests.size());
            for (int i = 0; i < requests.size(); i++) {
                EmailResult pending = interruption != null && started.get(i) == 1
                        ? EmailResult.failure("BATCH_INTERRUPTED", interruption)
                        : EmailResult.failure("BATCH_ABORTED");
                results.compareAndSet(i, null, pending);
                ordered.add(results.get(i));
            }
            return ordered;
        }
    }

    /** Builder for DefaultEmailClient. */
    public static final class Builder {
        private final MailTransport transport;
        private Executor executor;
        private RetryPolicy retryPolicy = RetryPolicy.defaults();
        private CircuitBreakerPolicy circuitBreakerPolicy = CircuitBreakerPolicy.defaults();

        private Builder(MailTransport transport) {
            this.transport = Objects.requireNonNull(transport, "transport");
        }

        /** @param executor caller-owned executor for async sends and batch workers
         * @return this builder */
        public Builder executor(Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        /** @param retryPolicy retry rules applied to every request; {@link RetryPolicy#none()} disables retries
         * @return this builder */
        public Builder retryPolicy(RetryPolicy retryPolicy) {
            this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
            return this;
        }

        /** @param circuitBreakerPolicy when to stop calling a failing server;
         *        {@link CircuitBreakerPolicy#disabled()} never opens the circuit
         * @return this builder */
        public Builder circuitBreaker(CircuitBreakerPolicy circuitBreakerPolicy) {
            this.circuitBreakerPolicy = Objects.requireNonNull(circuitBreakerPolicy, "circuitBreakerPolicy");
            return this;
        }

        /** @return new client; close it to release the owned async pool */
        public DefaultEmailClient build() {
            return new DefaultEmailClient(this);
        }
    }
}
