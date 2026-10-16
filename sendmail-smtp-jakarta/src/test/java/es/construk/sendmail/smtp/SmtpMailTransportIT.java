package es.construk.sendmail.smtp;

import es.construk.sendmail.DefaultEmailClient;
import es.construk.sendmail.EmailClient;
import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
import es.construk.sendmail.body.HtmlBody;

import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import es.construk.sendmail.test.SmtpSandbox;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class SmtpMailTransportIT {
    private static final int SMTP_PORT = 1025;
    private static final int API_PORT = 8025;
    private static final SmtpSandbox MAILPIT = new SmtpSandbox();

    @BeforeClass
    public static void startContainer() throws Exception {
        MAILPIT.start();
    }

    @AfterClass
    public static void stopContainer() throws Exception {
        MAILPIT.close();
    }

    @Test
    public void sendMailToMailpitContainer() throws Exception {
        String subject = "it-jakarta-" + System.currentTimeMillis();
        String recipient = "recipient@example.com";
        String sender = "sender@example.com";

        SmtpConfig config = SmtpConfig.builder()
                .host(MAILPIT.getHost())
                .port(MAILPIT.getMappedPort(SMTP_PORT))
                .auth(false).tlsMode(TlsMode.NONE)
                .defaultFrom(sender)
                .build();

        try (EmailClient client = new DefaultEmailClient(new SmtpMailTransport(config))) {
        EmailRequest request = EmailRequest.builder()
                .to(recipient)
                .subject(subject)
                .body(new HtmlBody("<html><body>integration body</body></html>"))
                .build();

        EmailResult result = client.send(request);
        Assert.assertTrue("Send failed: " + result.getErrorMessage(), result.isSuccess());

        String messagesPayload = waitForMessagesContaining(subject, 6000L);
        Assert.assertTrue("Subject was not captured by Mailpit payload: " + messagesPayload,
                messagesPayload.contains(subject));
        Assert.assertTrue("Sender was not captured by Mailpit payload: " + messagesPayload,
                messagesPayload.contains(sender));
        Assert.assertTrue("Recipient was not captured by Mailpit payload: " + messagesPayload,
                messagesPayload.contains(recipient));
        }
    }

    @Test
    public void startTlsRejectsUntrustedCertificatesAndSendsWithExplicitSandboxTrust() throws Exception {
        String subject = "it-starttls-jakarta-" + System.nanoTime();
        SmtpConfig.Builder config = SmtpConfig.builder().host(MAILPIT.getHost())
                .port(MAILPIT.getMappedPort(SMTP_PORT)).auth(false)
                .defaultFrom("sender@example.test").tlsMode(TlsMode.STARTTLS);
        EmailRequest request = EmailRequest.builder().to("recipient@example.test")
                .subject(subject).body(new es.construk.sendmail.body.PlainTextBody("TLS ñ")).build();
        EmailResult untrusted = new SmtpMailTransport(config.build()).send(request);
        Assert.assertFalse("Self-signed sandbox certificate must not be trusted by default", untrusted.isSuccess());
        Assert.assertNotNull(untrusted.getCause());
        // Trust this sandbox host only; hostname verification stays enabled.
        EmailResult accepted = new SmtpMailTransport(config.property("mail.smtp.ssl.trust", MAILPIT.getHost()).build())
                .send(request);
        if (!accepted.isSuccess()) throw new AssertionError(accepted.getErrorMessage(), accepted.getCause());
        Assert.assertEquals(250, accepted.getStatusCode());
        Assert.assertNotNull(accepted.getMessageId());
        Assert.assertTrue(waitForMessagesContaining(subject, 6000L).contains(subject));
    }

    @Test
    public void reusedStartTlsConnectionsDeliverAWholeBatch() throws Exception {
        String prefix = "it-batch-" + System.nanoTime() + "-";
        // Two messages per connection forces reconnects mid-batch; NOOP checks run over TLS.
        SmtpConfig config = SmtpConfig.builder().host(MAILPIT.getHost())
                .port(MAILPIT.getMappedPort(SMTP_PORT)).auth(false)
                .defaultFrom("sender@example.test").tlsMode(TlsMode.STARTTLS)
                .property("mail.smtp.ssl.trust", MAILPIT.getHost())
                .maxMessagesPerConnection(2).build();
        java.util.List<EmailRequest> requests = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            requests.add(EmailRequest.builder().to("recipient@example.test").subject(prefix + i)
                    .body(new es.construk.sendmail.body.PlainTextBody("batch " + i)).build());
        }
        try (DefaultEmailClient client = new DefaultEmailClient(new SmtpMailTransport(config))) {
            java.util.List<EmailResult> results = client.sendBatch(requests,
                    es.construk.sendmail.BatchOptions.builder().parallelism(2).build());
            for (EmailResult result : results) {
                if (!result.isSuccess()) throw new AssertionError(result.getErrorMessage(), result.getCause());
                Assert.assertEquals(250, result.getStatusCode());
            }
        }
        String payload = waitForMessagesContaining(prefix + 6, 6000L);
        for (int i = 0; i < 7; i++) {
            Assert.assertTrue("Missing batch message " + i, payload.contains(prefix + i));
        }
    }

    private String waitForMessagesContaining(String marker, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String lastPayload = "";
        while (System.currentTimeMillis() < deadline) {
            lastPayload = readMessagesPayload();
            if (lastPayload.contains(marker)) {
                return lastPayload;
            }
            Thread.sleep(250L);
        }
        return lastPayload;
    }

    private String readMessagesPayload() throws Exception {
        String url = "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(API_PORT) + "/api/v1/messages";
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);

        int status = connection.getResponseCode();
        Assert.assertEquals("Unexpected Mailpit API status", 200, status);

        StringBuilder payload = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                payload.append(line);
            }
        } finally {
            connection.disconnect();
        }
        return payload.toString();
    }
}
