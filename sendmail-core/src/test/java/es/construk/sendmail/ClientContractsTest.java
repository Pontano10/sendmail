package es.construk.sendmail;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class ClientContractsTest {
    private EmailRequest request(String subject) {
        return EmailRequest.builder().to("recipient@example.test").subject(subject).build();
    }

    @Test public void nullAndInvalidInputsDoNotSendAnything() {
        AtomicInteger calls = new AtomicInteger();
        try (DefaultEmailClient client = new DefaultEmailClient(r -> { calls.incrementAndGet(); return null; })) {
            assertThrows(EmailValidationException.class, () -> client.send(null));
            assertThrows(EmailValidationException.class, () -> client.sendBatch(null, null));
            assertThrows(EmailValidationException.class, () -> client.sendBatch(Arrays.asList(request("1"), null), null));
            assertTrue(client.sendBatch(Collections.emptyList(), null).isEmpty());
            assertEquals(0, calls.get());
        }
        assertThrows(NullPointerException.class, () -> new DefaultEmailClient(null));
        assertThrows(NullPointerException.class, () -> new DefaultEmailClient(r -> null, null));
    }

    @Test public void failuresAreConsistentAcrossSequentialParallelAndAsyncCalls() throws Exception {
        RuntimeException cause = new IllegalStateException("test failure");
        for (int workers : new int[]{1, 3}) {
            try (DefaultEmailClient client = new DefaultEmailClient(r -> {
                if ("null".equals(r.getSubject())) return null;
                if ("throw".equals(r.getSubject())) throw cause;
                return EmailResult.success(250, r.getSubject(), "250 OK");
            })) {
                List<EmailResult> results = client.sendBatch(
                        Arrays.asList(request("null"), request("throw"), request("ok")),
                        BatchOptions.builder().parallelism(workers).build());
                assertEquals(3, results.size());
                assertFalse(results.get(0).isSuccess());
                assertSame(cause, results.get(1).getCause());
                assertEquals("ok", results.get(2).getMessageId());
                assertSame(cause, client.sendAsync(request("throw")).toCompletableFuture().get(2, TimeUnit.SECONDS).getCause());
            }
        }
    }

    @Test public void parallelResultsRetainInputOrderAndBoundConcurrency() {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger max = new AtomicInteger();
        CountDownLatch pair = new CountDownLatch(2);
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            int concurrent = active.incrementAndGet();
            max.accumulateAndGet(concurrent, Math::max);
            pair.countDown();
            try { assertTrue(pair.await(2, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            finally { active.decrementAndGet(); }
            return EmailResult.success(r.getSubject(), "250 OK");
        })) {
            List<EmailResult> results = client.sendBatch(
                    Arrays.asList(request("1"), request("2"), request("3"), request("4")),
                    BatchOptions.builder().parallelism(2).build());
            for (int i = 0; i < results.size(); i++) assertEquals(String.valueOf(i + 1), results.get(i).getMessageId());
            assertEquals(2, max.get());
        }
    }

    @Test public void failFastDoesNotMislabelAnAlreadyRunningSuccessfulSend() {
        CountDownLatch both = new CountDownLatch(2);
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            both.countDown();
            try { assertTrue(both.await(2, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            return "ok".equals(r.getSubject()) ? EmailResult.success("accepted", "250 OK") : EmailResult.failure("rejected");
        })) {
            List<EmailResult> results = client.sendBatch(Arrays.asList(request("fail"), request("ok")),
                    BatchOptions.builder().parallelism(2).failFast(true).build());
            assertFalse(results.get(0).isSuccess());
            assertTrue(results.get(1).isSuccess());
            assertEquals("accepted", results.get(1).getMessageId());
        }
    }

    @Test public void preInterruptedBatchDoesNotStartSending() {
        AtomicInteger calls = new AtomicInteger();
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            calls.incrementAndGet(); return EmailResult.success("id", "OK");
        })) {
            Thread.currentThread().interrupt();
            try {
                List<EmailResult> results = client.sendBatch(Arrays.asList(request("1"), request("2"), request("3")),
                        BatchOptions.builder().parallelism(2).build());
                assertTrue(Thread.currentThread().isInterrupted());
                assertEquals("BATCH_ABORTED", results.get(0).getErrorMessage());
                assertEquals("BATCH_ABORTED", results.get(2).getErrorMessage());
                assertEquals(0, calls.get());
            } finally { Thread.interrupted(); }
        }
    }

    @Test public void interruptionCancelsRunningBatchAndPreservesFlag() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<List<EmailResult>> results = new AtomicReference<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            started.countDown();
            try { release.await(); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return EmailResult.failure("transport interrupted");
        })) {
            Thread caller = new Thread(() -> {
                results.set(client.sendBatch(Arrays.asList(request("1"), request("2"), request("3")),
                        BatchOptions.builder().parallelism(2).build()));
                interrupted.set(Thread.currentThread().isInterrupted());
            });
            caller.start();
            try {
                assertTrue(started.await(2, TimeUnit.SECONDS));
                caller.interrupt();
                caller.join(2000);
                assertFalse(caller.isAlive());
                assertTrue(interrupted.get());
                // The caller works one request itself, so it reports the transport's own result for it.
                for (int i = 0; i < 2; i++) {
                    String message = results.get().get(i).getErrorMessage();
                    assertTrue(message, "BATCH_INTERRUPTED".equals(message) || "transport interrupted".equals(message));
                }
                assertEquals("BATCH_ABORTED", results.get().get(2).getErrorMessage());
            } finally { release.countDown(); caller.interrupt(); caller.join(2000); }
        }
    }

    @Test public void executorOwnershipAndRejectionAreExplicit() throws Exception {
        ExecutorService external = Executors.newSingleThreadExecutor();
        try {
            DefaultEmailClient client = new DefaultEmailClient(r -> EmailResult.success("id", "OK"), external);
            client.close();
            assertFalse(external.isShutdown());
            assertTrue(client.sendAsync(request("1")).toCompletableFuture().get(2, TimeUnit.SECONDS).isSuccess());
        } finally { external.shutdownNow(); }
        DefaultEmailClient owned = new DefaultEmailClient(r -> null);
        owned.close();
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> owned.sendAsync(request("1")).toCompletableFuture().get(2, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof RejectedExecutionException);
    }

    @Test public void saturatedAsyncClientRejectsWithoutStartingExtraWorkers() throws Exception {
        int workers = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        CountDownLatch started = new CountDownLatch(workers);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        List<CompletableFuture<EmailResult>> accepted = new ArrayList<>();
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
            started.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException failure) { throw new AssertionError(failure); }
            finally { active.decrementAndGet(); }
            return EmailResult.success("id", "OK");
        })) {
            try {
                for (int i = 0; i < workers; i++) accepted.add(client.sendAsync(request("worker")).toCompletableFuture());
                assertTrue(started.await(2, TimeUnit.SECONDS));
                for (int i = 0; i < 256; i++) accepted.add(client.sendAsync(request("queued")).toCompletableFuture());
                ExecutionException failure = assertThrows(ExecutionException.class,
                        () -> client.sendAsync(request("excess")).toCompletableFuture().get(2, TimeUnit.SECONDS));
                assertTrue(failure.getCause() instanceof RejectedExecutionException);
                assertEquals(workers, maximum.get());
            } finally { release.countDown(); }
            for (CompletableFuture<EmailResult> future : accepted) assertTrue(future.get(2, TimeUnit.SECONDS).isSuccess());
        }
    }

    @Test public void recipientsMayBeOnlyCcOrBccAndOptionsNormalize() {
        try (DefaultEmailClient client = new DefaultEmailClient(r -> EmailResult.success("id", "OK"))) {
            assertTrue(client.send(EmailRequest.builder().cc("copy@example.test").build()).isSuccess());
            assertTrue(client.send(EmailRequest.builder().bcc("hidden@example.test").build()).isSuccess());
        }
        assertEquals(1, BatchOptions.builder().parallelism(0).build().getParallelism());
        assertEquals(64, BatchOptions.builder().parallelism(64).build().getParallelism());
        assertThrows(IllegalArgumentException.class, () -> BatchOptions.builder().parallelism(65).build());
        assertThrows(IllegalArgumentException.class, () -> BatchOptions.builder().parallelism(Integer.MAX_VALUE).build());
        assertFalse(BatchOptions.defaults().isFailFast());
    }

    @Test public void failureResultsKeepStatusAndCause() {
        Exception cause = new Exception("rejected");
        EmailResult failed = EmailResult.failure(550, "rejected", cause);
        assertFalse(failed.isSuccess());
        assertEquals(550, failed.getStatusCode());
        assertSame(cause, failed.getCause());
        assertEquals("rejected", failed.getErrorMessage());
        assertNull(failed.getMessageId());
    }

    @Test public void batchOpensOneSessionPerWorkerAndClosesIt() {
        AtomicInteger opened = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        AtomicInteger sent = new AtomicInteger();
        MailTransport transport = new MailTransport() {
            public EmailResult send(EmailRequest r) { throw new AssertionError("batch must use sessions"); }
            public MailSession openSession() {
                opened.incrementAndGet();
                return new MailSession() {
                    public EmailResult send(EmailRequest r) { sent.incrementAndGet(); return EmailResult.success(r.getSubject(), "250 OK"); }
                    public void close() { closed.incrementAndGet(); }
                };
            }
        };
        List<EmailRequest> requests = new ArrayList<>();
        for (int i = 0; i < 20; i++) requests.add(request(String.valueOf(i)));
        for (int workers : new int[]{1, 4}) {
            opened.set(0); closed.set(0); sent.set(0);
            try (DefaultEmailClient client = new DefaultEmailClient(transport)) {
                List<EmailResult> results = client.sendBatch(requests, BatchOptions.builder().parallelism(workers).build());
                for (int i = 0; i < results.size(); i++) assertEquals(String.valueOf(i), results.get(i).getMessageId());
            }
            assertEquals(20, sent.get());
            assertTrue(opened.get() >= 1 && opened.get() <= workers);
            assertEquals(opened.get(), closed.get());
        }
    }

    @Test public void sessionOpenFailuresAreReportedPerRequest() {
        MailTransport transport = new MailTransport() {
            public EmailResult send(EmailRequest r) { return EmailResult.success("id", "OK"); }
            public MailSession openSession() { throw new IllegalStateException("no connection"); }
        };
        try (DefaultEmailClient client = new DefaultEmailClient(transport)) {
            List<EmailResult> results = client.sendBatch(Arrays.asList(request("1"), request("2")),
                    BatchOptions.builder().parallelism(1).build());
            for (EmailResult result : results) {
                assertFalse(result.isSuccess());
                assertTrue(result.getCause() instanceof IllegalStateException);
            }
        }
    }

    @Test public void suppliedExecutorRunsBatchHelpersAndCallerInsideItDoesNotDeadlock() throws Exception {
        ExecutorService single = Executors.newSingleThreadExecutor();
        Set<String> threads = ConcurrentHashMap.newKeySet();
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            threads.add(Thread.currentThread().getName());
            return EmailResult.success(r.getSubject(), "250 OK");
        }, single)) {
            List<EmailRequest> requests = new ArrayList<>();
            for (int i = 0; i < 8; i++) requests.add(request(String.valueOf(i)));
            // The caller occupies the executor's only thread; helpers queued behind it never start.
            List<EmailResult> results = single.submit(() ->
                    client.sendBatch(requests, BatchOptions.builder().parallelism(4).build())).get(5, TimeUnit.SECONDS);
            for (EmailResult result : results) assertTrue(result.isSuccess());
            assertEquals(8, results.size());
        } finally { single.shutdownNow(); }
        assertEquals(1, threads.size());
    }

    @Test public void unexpectedHelperErrorsFailTheBatch() {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch both = new CountDownLatch(2);
        try (DefaultEmailClient client = new DefaultEmailClient(r -> {
            both.countDown();
            try { both.await(2, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            if (calls.incrementAndGet() == 1) throw new AssertionError("fatal");
            return EmailResult.success("id", "OK");
        })) {
            Throwable failure = null;
            try { client.sendBatch(Arrays.asList(request("1"), request("2")), BatchOptions.builder().parallelism(2).build()); }
            catch (Throwable thrown) { failure = thrown; }
            assertNotNull(failure);
            assertTrue(failure instanceof AssertionError || failure.getCause() instanceof AssertionError);
        }
    }

    @Test public void retriesTransientFailuresUpToTheLimit() {
        AtomicInteger calls = new AtomicInteger();
        RetryPolicy policy = RetryPolicy.builder().maxAttempts(3).initialBackoffMs(0).build();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> calls.incrementAndGet() < 3
                ? EmailResult.failure(451, "try later", null) : EmailResult.success("id", "250 OK"))
                .retryPolicy(policy).build()) {
            assertTrue(client.send(request("1")).isSuccess());
            assertEquals(3, calls.get());
            calls.set(-10);
            EmailResult exhausted = client.send(request("2"));
            assertEquals(451, exhausted.getStatusCode());
            assertEquals(-7, calls.get());
        }
    }

    @Test public void permanentFailuresAreNotRetried() {
        AtomicInteger calls = new AtomicInteger();
        RetryPolicy policy = RetryPolicy.builder().maxAttempts(5).initialBackoffMs(0).build();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            calls.incrementAndGet(); return EmailResult.failure(550, "no such user", null);
        }).retryPolicy(policy).build()) {
            assertEquals(550, client.send(request("1")).getStatusCode());
            assertEquals(1, calls.get());
        }
    }

    @Test public void interruptionStopsRetryBackoff() {
        AtomicInteger calls = new AtomicInteger();
        RetryPolicy policy = RetryPolicy.builder().maxAttempts(3).initialBackoffMs(60000).maxBackoffMs(60000).build();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            calls.incrementAndGet(); return EmailResult.failure(421, "busy", null);
        }).retryPolicy(policy).build()) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(421, client.send(request("1")).getStatusCode());
                assertEquals(1, calls.get());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
        }
    }

    @Test public void retryBackoffSleepsAndCanBeInterrupted() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        RetryPolicy policy = RetryPolicy.builder().maxAttempts(3).initialBackoffMs(10).maxBackoffMs(60000).multiplier(10000).build();
        CountDownLatch firstFailure = new CountDownLatch(1);
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            if (calls.incrementAndGet() == 2) firstFailure.countDown();
            return EmailResult.failure(421, "busy", null);
        }).retryPolicy(policy).build()) {
            AtomicReference<EmailResult> result = new AtomicReference<>();
            Thread caller = new Thread(() -> result.set(client.send(request("1"))));
            caller.start();
            // The second attempt follows a 10 ms wait; the third would wait 60 s.
            assertTrue(firstFailure.await(2, TimeUnit.SECONDS));
            caller.interrupt();
            caller.join(2000);
            assertFalse(caller.isAlive());
            assertEquals(2, calls.get());
            assertEquals(421, result.get().getStatusCode());
        }
    }

    @Test public void clientsRetryTransientFailuresByDefault() {
        RetryPolicy defaults = RetryPolicy.defaults();
        assertEquals(3, defaults.getMaxAttempts());
        assertEquals(1000, defaults.backoffMs(1));
        assertEquals(2000, defaults.backoffMs(2));
        assertTrue(defaults.shouldRetry(EmailResult.failure(451, "try later")));
        assertFalse(defaults.shouldRetry(EmailResult.failure(550, "no such user")));
        assertEquals(3, RetryPolicy.builder().build().getMaxAttempts());
        ExecutorService external = Executors.newSingleThreadExecutor();
        try (DefaultEmailClient owned = new DefaultEmailClient(r -> null);
             DefaultEmailClient supplied = new DefaultEmailClient(r -> null, external);
             DefaultEmailClient built = DefaultEmailClient.builder(r -> null).build();
             DefaultEmailClient disabled = DefaultEmailClient.builder(r -> null).retryPolicy(RetryPolicy.none()).build()) {
            assertSame(defaults, owned.getRetryPolicy());
            assertSame(defaults, supplied.getRetryPolicy());
            assertSame(defaults, built.getRetryPolicy());
            assertEquals(1, disabled.getRetryPolicy().getMaxAttempts());
        } finally { external.shutdownNow(); }
    }

    @Test public void retryPolicyValidatesAndComputesBackoff() {
        RetryPolicy policy = RetryPolicy.builder().maxAttempts(4).initialBackoffMs(100).multiplier(3).maxBackoffMs(500).build();
        assertEquals(100, policy.backoffMs(1));
        assertEquals(300, policy.backoffMs(2));
        assertEquals(500, policy.backoffMs(3));
        assertEquals(1, RetryPolicy.none().getMaxAttempts());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().maxAttempts(0).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().maxAttempts(11).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().initialBackoffMs(-1).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().initialBackoffMs(10).maxBackoffMs(5).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().multiplier(0.5).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().multiplier(Double.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().multiplier(Double.POSITIVE_INFINITY).build());
        assertThrows(NullPointerException.class, () -> RetryPolicy.builder().retryOn(null));
        RetryPolicy custom = RetryPolicy.builder().maxAttempts(2).retryOn(r -> "retry".equals(r.getErrorMessage())).build();
        assertTrue(custom.shouldRetry(EmailResult.failure("retry")));
        assertFalse(custom.shouldRetry(EmailResult.success("id", "OK")));
        assertFalse(custom.shouldRetry(null));
    }

    @Test public void transientFailureDetection() {
        assertFalse(RetryPolicy.isTransientFailure(null));
        assertFalse(RetryPolicy.isTransientFailure(EmailResult.success(250, "id", "OK")));
        assertTrue(RetryPolicy.isTransientFailure(EmailResult.failure(421, "busy")));
        assertFalse(RetryPolicy.isTransientFailure(EmailResult.failure(500, "bad")));
        assertFalse(RetryPolicy.isTransientFailure(EmailResult.failure(399, "odd")));
        assertTrue(RetryPolicy.isTransientFailure(EmailResult.failure("down",
                new RuntimeException(new java.net.ConnectException("refused")))));
        assertFalse(RetryPolicy.isTransientFailure(EmailResult.failure("timeout", new java.net.SocketTimeoutException())));
        Exception first = new Exception("a");
        Exception second = new Exception("b", first);
        first.initCause(second);
        assertFalse(RetryPolicy.isTransientFailure(EmailResult.failure("cycle", first)));
    }

    @Test public void builderRejectsNullCollaborators() {
        assertThrows(NullPointerException.class, () -> DefaultEmailClient.builder(null));
        assertThrows(NullPointerException.class, () -> DefaultEmailClient.builder(r -> null).executor(null));
        assertThrows(NullPointerException.class, () -> DefaultEmailClient.builder(r -> null).retryPolicy(null));
        MailTransport plain = r -> EmailResult.success("id", "OK");
        try (MailSession session = plain.openSession()) { assertTrue(session.send(request("1")).isSuccess()); }
    }
}
