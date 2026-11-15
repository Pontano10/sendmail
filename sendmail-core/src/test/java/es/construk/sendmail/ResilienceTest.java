package es.construk.sendmail;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class ResilienceTest {
    private static EmailRequest request(String subject) {
        return EmailRequest.builder().to("recipient@example.test").subject(subject).build();
    }

    private static EmailResult busy() {
        return EmailResult.failure(451, "try later", null);
    }

    @Test public void jitterVariesWaitsWithinBoundsAndNeverPassesTheMaximum() {
        RetryPolicy policy = RetryPolicy.builder().initialBackoffMs(1000).maxBackoffMs(30000).build();
        assertEquals(0.2, policy.getJitter(), 0.0);
        assertEquals(800, policy.delayMs(1, 0.0));
        assertEquals(1000, policy.delayMs(1, 0.5));
        assertTrue(policy.delayMs(1, 0.9999) >= 1199 && policy.delayMs(1, 0.9999) <= 1200);
        RetryPolicy capped = RetryPolicy.builder().initialBackoffMs(1000).maxBackoffMs(1000).build();
        assertEquals(1000, capped.delayMs(1, 0.9999));
        RetryPolicy exact = RetryPolicy.builder().initialBackoffMs(1000).jitter(0).build();
        assertEquals(1000, exact.delayMs(1, 0.0));
        assertEquals(1000, exact.delayMs(1, 0.9999));
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().jitter(-0.1).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().jitter(1.5).build());
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder().jitter(Double.NaN).build());
    }

    @Test public void aWaitingRetryDoesNotHoldTheExecutorThread() throws Exception {
        ExecutorService single = Executors.newSingleThreadExecutor();
        AtomicInteger slowCalls = new AtomicInteger();
        RetryPolicy retry = RetryPolicy.builder().initialBackoffMs(400).jitter(0).build();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            if (!"slow".equals(r.getSubject())) return EmailResult.success("quick", "250 OK");
            return slowCalls.incrementAndGet() == 1 ? busy() : EmailResult.success("slow", "250 OK");
        }).executor(single).retryPolicy(retry).build()) {
            CompletableFuture<EmailResult> slow = client.sendAsync(request("slow")).toCompletableFuture();
            while (slowCalls.get() == 0) Thread.sleep(5);
            long started = System.nanoTime();
            EmailResult quick = client.sendAsync(request("quick")).toCompletableFuture().get(2, TimeUnit.SECONDS);
            long quickMs = (System.nanoTime() - started) / 1_000_000L;
            assertTrue(quick.isSuccess());
            assertTrue("quick waited " + quickMs + " ms behind a sleeping retry", quickMs < 300);
            assertFalse(slow.isDone());
            assertEquals("slow", slow.get(2, TimeUnit.SECONDS).getMessageId());
            assertEquals(2, slowCalls.get());
        } finally { single.shutdownNow(); }
    }

    @Test public void closingCompletesWaitingRetriesWithTheirLastResult() throws Exception {
        CountDownLatch attempted = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            calls.incrementAndGet();
            attempted.countDown();
            return busy();
        }).retryPolicy(RetryPolicy.builder().initialBackoffMs(60000).maxBackoffMs(60000).build()).build();
        CompletableFuture<EmailResult> future = client.sendAsync(request("1")).toCompletableFuture();
        assertTrue(attempted.await(2, TimeUnit.SECONDS));
        Thread.sleep(50); // let the failed attempt schedule its retry
        client.close();
        EmailResult last = future.get(2, TimeUnit.SECONDS);
        assertEquals(451, last.getStatusCode());
        assertEquals(1, calls.get());
    }

    @Test public void cancellingStopsFurtherRetries() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            calls.incrementAndGet();
            return busy();
        }).retryPolicy(RetryPolicy.builder().initialBackoffMs(150).jitter(0).build()).build()) {
            CompletableFuture<EmailResult> future = client.sendAsync(request("1")).toCompletableFuture();
            while (calls.get() == 0) Thread.sleep(5);
            Thread.sleep(20);
            assertTrue(future.cancel(false));
            Thread.sleep(400);
            assertEquals(1, calls.get());
        }
    }

    @Test public void circuitOpensAfterConsecutiveFailuresAndClosesAfterASuccessfulTrial() {
        AtomicLong now = new AtomicLong();
        Circuit circuit = new Circuit(CircuitBreakerPolicy.builder().failureThreshold(2).openDurationMs(1000).build(),
                now::get);
        assertTrue(circuit.allowAttempt());
        circuit.record(busy());
        assertFalse(circuit.isOpen());
        circuit.record(EmailResult.failure("down", new RuntimeException(new IOException("reset"))));
        assertTrue(circuit.isOpen());
        assertFalse(circuit.allowAttempt());

        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1000));
        assertTrue(circuit.allowAttempt());
        assertFalse("only one trial at a time", circuit.allowAttempt());
        circuit.record(busy());
        assertTrue(circuit.isOpen());
        assertFalse(circuit.allowAttempt());

        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1000));
        assertTrue(circuit.allowAttempt());
        circuit.record(EmailResult.success("id", "250 OK"));
        assertFalse(circuit.isOpen());
        assertTrue(circuit.allowAttempt());
    }

    @Test public void aTrialThatThrowsAnErrorDoesNotKeepTheCircuitOpenForever() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        MailTransport transport = request -> {
            if (calls.incrementAndGet() == 2) throw new AssertionError("broken transport");
            return calls.get() == 1 ? busy() : EmailResult.success("id", "250 OK");
        };
        try (DefaultEmailClient client = DefaultEmailClient.builder(transport).retryPolicy(RetryPolicy.none())
                .circuitBreaker(CircuitBreakerPolicy.builder().failureThreshold(1).openDurationMs(1).build()).build()) {
            assertFalse(client.send(request("down")).isSuccess());
            Thread.sleep(5);
            assertThrows(AssertionError.class, () -> client.send(request("trial")));
            Thread.sleep(5);
            assertTrue(client.send(request("next trial")).isSuccess());
        }
    }

    @Test public void localFailuresDoNotCountAgainstTheServer() {
        class Local extends IOException implements es.construk.sendmail.internal.LocalFailure { }
        assertFalse(Circuit.isServerFailure(EmailResult.failure("unreadable attachment", new Local())));
    }

    @Test public void aLocalFailureNeitherClosesTheCircuitNorResetsTheCount() {
        class Local extends IOException implements es.construk.sendmail.internal.LocalFailure { }
        AtomicLong now = new AtomicLong();
        Circuit circuit = new Circuit(CircuitBreakerPolicy.builder().failureThreshold(2).openDurationMs(1000).build(),
                now::get);
        circuit.record(busy());
        circuit.record(EmailResult.failure("unreadable attachment", new Local()));
        circuit.record(busy());
        assertTrue("the local failure must not reset the count", circuit.isOpen());

        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1000));
        assertTrue(circuit.allowAttempt());
        circuit.record(EmailResult.failure("unreadable attachment", new Local()));
        assertTrue("a trial that never reached the server proves nothing", circuit.isOpen());
        assertTrue("the trial slot is released", circuit.allowAttempt());
    }

    @Test public void reachableServerRepliesResetTheCount() {
        Circuit circuit = new Circuit(CircuitBreakerPolicy.builder().failureThreshold(2).build());
        circuit.record(busy());
        circuit.record(EmailResult.failure(550, "no such user", null));
        circuit.record(busy());
        assertFalse(circuit.isOpen());
        circuit.record(EmailResult.failure("Transport failed", new IllegalStateException("bug")));
        circuit.record(busy());
        assertFalse(circuit.isOpen());
        circuit.record(busy());
        assertTrue(circuit.isOpen());

        Circuit disabled = new Circuit(CircuitBreakerPolicy.disabled());
        for (int i = 0; i < 20; i++) disabled.record(busy());
        assertFalse(disabled.isOpen());
        assertTrue(disabled.allowAttempt());
        assertFalse(Circuit.isServerFailure(null));
        assertFalse(Circuit.isServerFailure(EmailResult.success("id", "OK")));
    }

    @Test public void anOpenCircuitRefusesSendsWithoutCallingTheTransport() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (DefaultEmailClient client = DefaultEmailClient.builder(r -> {
            calls.incrementAndGet();
            return busy();
        }).retryPolicy(RetryPolicy.none())
                .circuitBreaker(CircuitBreakerPolicy.builder().failureThreshold(2).openDurationMs(60000).build())
                .build()) {
            assertEquals(451, client.send(request("1")).getStatusCode());
            assertEquals(451, client.send(request("2")).getStatusCode());
            assertTrue(client.isCircuitOpen());
            EmailResult refused = client.send(request("3"));
            assertFalse(refused.isSuccess());
            assertEquals(DefaultEmailClient.CIRCUIT_OPEN, refused.getErrorMessage());
            assertEquals(DefaultEmailClient.CIRCUIT_OPEN,
                    client.sendAsync(request("4")).toCompletableFuture().get(2, TimeUnit.SECONDS).getErrorMessage());
            assertEquals(2, calls.get());
            assertEquals(2, client.getCircuitBreakerPolicy().getFailureThreshold());
        }
    }

    @Test public void circuitBreakerPolicyDefaultsAndValidation() {
        CircuitBreakerPolicy defaults = CircuitBreakerPolicy.defaults();
        assertTrue(defaults.isEnabled());
        assertEquals(5, defaults.getFailureThreshold());
        assertEquals(30000, defaults.getOpenDurationMs());
        assertFalse(CircuitBreakerPolicy.disabled().isEnabled());
        assertThrows(IllegalArgumentException.class, () -> CircuitBreakerPolicy.builder().failureThreshold(0).build());
        assertThrows(IllegalArgumentException.class, () -> CircuitBreakerPolicy.builder().openDurationMs(0).build());
        assertThrows(NullPointerException.class, () -> DefaultEmailClient.builder(r -> null).circuitBreaker(null));
        try (DefaultEmailClient client = new DefaultEmailClient(r -> null)) {
            assertSame(defaults, client.getCircuitBreakerPolicy());
            assertFalse(client.isCircuitOpen());
        }
    }
}
