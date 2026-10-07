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
                assertEquals("BATCH_INTERRUPTED", results.get().get(0).getErrorMessage());
                assertEquals("BATCH_INTERRUPTED", results.get().get(1).getErrorMessage());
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

    @Test public void cleanupDiagnosticsPreserveAcceptanceAndAreImmutable() {
        Exception cleanup = new Exception("cleanup");
        EmailResult original = EmailResult.success(250, "id", "250 OK");
        EmailResult withCleanup = original.withCleanupError(cleanup);
        assertTrue(withCleanup.isSuccess());
        assertEquals(250, withCleanup.getStatusCode());
        assertEquals("id", withCleanup.getMessageId());
        assertNull(withCleanup.getErrorMessage());
        assertNull(withCleanup.getCause());
        assertTrue(original.getCleanupErrors().isEmpty());
        assertSame(cleanup, withCleanup.getCleanupErrors().get(0));
        assertThrows(UnsupportedOperationException.class, () -> withCleanup.getCleanupErrors().clear());
        EmailResult failed = EmailResult.failure(550, "rejected", cleanup).withCleanupError(cleanup);
        assertEquals(550, failed.getStatusCode());
        assertSame(cleanup, failed.getCause());
        assertEquals("rejected", failed.getErrorMessage());
    }
}
