package es.construk.sendmail;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class DefaultEmailClientTest {

    @Test
    public void sendAsyncReturnsResult() throws Exception {
        MailTransport transport = request -> EmailResult.success(250, "id", "OK");
        DefaultEmailClient client = new DefaultEmailClient(transport);

        CompletionStage<EmailResult> future = client.sendAsync(EmailRequest.builder()
                .to("to@example.com")
                .subject("subject")
                .build());

        EmailResult result = future.toCompletableFuture().get(2, TimeUnit.SECONDS);
        Assert.assertTrue(result.isSuccess());
        Assert.assertEquals(250, result.getStatusCode());
    }

    @Test
    public void sendBatchFailFastAbortsRemaining() {
        AtomicInteger counter = new AtomicInteger();
        MailTransport transport = request -> {
            int index = counter.incrementAndGet();
            if (index == 2) {
                return EmailResult.failure(500, "FAIL");
            }
            return EmailResult.success(250, "id-" + index, "OK");
        };

        DefaultEmailClient client = new DefaultEmailClient(transport);
        List<EmailRequest> requests = Arrays.asList(
                EmailRequest.builder().to("a@b.com").subject("1").build(),
                EmailRequest.builder().to("a@b.com").subject("2").build(),
                EmailRequest.builder().to("a@b.com").subject("3").build()
        );

        List<EmailResult> results = client.sendBatch(requests, BatchOptions.builder().failFast(true).parallelism(1).build());
        Assert.assertEquals(3, results.size());

        int failIndex = -1;
        for (int i = 0; i < results.size(); i++) {
            EmailResult result = results.get(i);
            if ("FAIL".equals(result.getErrorMessage())) {
                failIndex = i;
                break;
            }
        }

        Assert.assertTrue("Expected one transport failure", failIndex >= 0);
        for (int i = failIndex + 1; i < results.size(); i++) {
            Assert.assertFalse(results.get(i).isSuccess());
            Assert.assertEquals("BATCH_ABORTED", results.get(i).getErrorMessage());
        }
    }

    @Test(expected = EmailValidationException.class)
    public void sendRequiresRecipients() {
        MailTransport transport = request -> EmailResult.success(250, "id", "OK");
        DefaultEmailClient client = new DefaultEmailClient(transport);
        client.send(EmailRequest.builder().subject("no recipients").build());
    }
}
