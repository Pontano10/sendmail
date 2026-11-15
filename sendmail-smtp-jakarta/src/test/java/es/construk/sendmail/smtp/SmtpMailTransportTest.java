package es.construk.sendmail.smtp;

import es.construk.sendmail.BatchOptions;
import es.construk.sendmail.DefaultEmailClient;
import es.construk.sendmail.EmailClient;
import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
import es.construk.sendmail.MailSession;
import es.construk.sendmail.RetryPolicy;
import es.construk.sendmail.TrackingOptions;
import es.construk.sendmail.attachment.AttachmentSources;
import es.construk.sendmail.body.HtmlBody;
import es.construk.sendmail.body.PlainTextBody;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

public class SmtpMailTransportTest {
    private TestSmtpServer server;

    @Before
    public void setUp() throws Exception {
        server = TestSmtpServer.start();
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void sendHtmlWithTracking() throws Exception {
        SmtpConfig config = SmtpConfig.builder()
                .host("127.0.0.1")
                .port(server.getPort())
                .auth(false).tlsMode(TlsMode.NONE)
                .defaultFrom("default@example.com")
                .property("mail.smtp.starttls.required", "false")
                .build();

        EmailClient client = new DefaultEmailClient(new SmtpMailTransport(config));
        EmailRequest request = EmailRequest.builder()
                .to("to@example.com")
                .subject("Hello")
                .body(new HtmlBody("<html><body>Hola</body></html>"))
                .tracking(TrackingOptions.builder().pixelUrl("https://tracking/pixel").param("id", "123").build())
                .build();

        EmailResult result = client.send(request);
        Assert.assertTrue("Send failed: " + result.getErrorMessage(), result.isSuccess());

        String data = server.awaitMessage(2000);
        Assert.assertNotNull(data);
        Assert.assertTrue(data.contains("Subject: Hello"));
        Assert.assertTrue(data.contains("From: default@example.com"));
        Assert.assertTrue(data.contains("https://tracking/pixel?id=123"));
    }

    @Test
    public void sendWithAttachmentAndOverrideFrom() throws Exception {
        File temp = File.createTempFile("sendmail-test-", ".txt");
        temp.deleteOnExit();
        try (FileWriter writer = new FileWriter(temp)) {
            writer.write("content");
        }

        SmtpConfig config = SmtpConfig.builder()
                .host("127.0.0.1")
                .port(server.getPort())
                .auth(false).tlsMode(TlsMode.NONE)
                .defaultFrom("default@example.com")
                .property("mail.smtp.starttls.required", "false")
                .build();

        EmailClient client = new DefaultEmailClient(new SmtpMailTransport(config));
        EmailRequest request = EmailRequest.builder()
                .from("override@example.com")
                .to("to@example.com")
                .subject("Attachment")
                .body(new PlainTextBody("See attachment"))
                .attachment(AttachmentSources.fromFile(temp))
                .build();

        EmailResult result = client.send(request);
        Assert.assertTrue("Send failed: " + result.getErrorMessage(), result.isSuccess());

        String data = server.awaitMessage(2000);
        Assert.assertNotNull(data);
        Assert.assertTrue(data.contains("From: override@example.com"));
        Assert.assertTrue(data.contains("Content-Disposition: attachment"));
        Assert.assertTrue(data.contains(temp.getName()));
    }

    @Test
    public void aRecipientEntryCannotSmuggleExtraRecipients() throws Exception {
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        for (String entry : new String[] {"victim@example.com,attacker@example.net",
                "victim@example.com, attacker@example.net", "<victim@example.com>,<attacker@example.net>"}) {
            EmailResult result = transport.send(EmailRequest.builder().to(entry).subject("s")
                    .body(new PlainTextBody("x")).build());
            Assert.assertFalse(entry, result.isSuccess());
            Assert.assertTrue(result.getErrorMessage(), result.getErrorMessage().contains("single address"));
        }
        // A quoted display name containing a comma is still one mailbox.
        EmailResult ok = transport.send(EmailRequest.builder().to("\"Doe, Jane\" <jane@example.com>", "bob@example.com")
                .subject("s").body(new PlainTextBody("x")).build());
        Assert.assertTrue(ok.getErrorMessage(), ok.isSuccess());
    }

    private SmtpConfig.Builder plainConfig() {
        return SmtpConfig.builder().host("127.0.0.1").port(server.getPort())
                .auth(false).tlsMode(TlsMode.NONE).defaultFrom("default@example.com")
                .connectionTimeoutMs(2000).readTimeoutMs(2000).writeTimeoutMs(2000);
    }

    private EmailRequest message(String subject) {
        return EmailRequest.builder().to("to@example.com").subject(subject).body(new PlainTextBody(subject)).build();
    }

    @Test
    public void sessionReusesOneConnectionForSeveralMessages() {
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        try (MailSession session = transport.openSession()) {
            for (int i = 0; i < 3; i++) {
                EmailResult result = session.send(message("reuse-" + i));
                Assert.assertTrue(result.getErrorMessage(), result.isSuccess());
                Assert.assertEquals(250, result.getStatusCode());
            }
        }
        Assert.assertEquals(3, server.messages().size());
        Assert.assertEquals(1, server.connections());
    }

    @Test
    public void sessionReconnectsAfterTheConfiguredMessageCount() {
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().maxMessagesPerConnection(2).build());
        try (MailSession session = transport.openSession()) {
            for (int i = 0; i < 5; i++) Assert.assertTrue(session.send(message("limit-" + i)).isSuccess());
        }
        Assert.assertEquals(5, server.messages().size());
        Assert.assertEquals(3, server.connections());
    }

    @Test
    public void sessionReconnectsWhenTheServerDroppedAnIdleConnection() {
        server.dropConnectionAfterEachMessage();
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        try (MailSession session = transport.openSession()) {
            for (int i = 0; i < 3; i++) {
                EmailResult result = session.send(message("dropped-" + i));
                Assert.assertTrue(result.getErrorMessage(), result.isSuccess());
            }
        }
        Assert.assertEquals(3, server.messages().size());
        Assert.assertEquals(3, server.connections());
    }

    @Test
    public void transientRejectionReportsStatusAndTheNextMessageUsesAFreshConnection() {
        server.failNextMailFrom(1);
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        try (MailSession session = transport.openSession()) {
            EmailResult rejected = session.send(message("rejected"));
            Assert.assertFalse(rejected.isSuccess());
            Assert.assertEquals(451, rejected.getStatusCode());
            Assert.assertTrue(RetryPolicy.isTransientFailure(rejected));
            Assert.assertTrue(session.send(message("accepted")).isSuccess());
        }
        Assert.assertEquals(1, server.messages().size());
        Assert.assertEquals(2, server.connections());
    }

    @Test
    public void clientRetriesTransientFailures() {
        server.failNextMailFrom(2);
        RetryPolicy retry = RetryPolicy.builder().maxAttempts(3).initialBackoffMs(0).build();
        try (DefaultEmailClient client = DefaultEmailClient.builder(new SmtpMailTransport(plainConfig().build()))
                .retryPolicy(retry).build()) {
            EmailResult result = client.send(message("retried"));
            Assert.assertTrue(result.getErrorMessage(), result.isSuccess());
        }
        Assert.assertEquals(1, server.messages().size());
        Assert.assertEquals(3, server.connections());
    }

    @Test
    public void sequentialBatchUsesASingleConnection() {
        List<EmailRequest> requests = new ArrayList<>();
        for (int i = 0; i < 6; i++) requests.add(message("batch-" + i));
        try (DefaultEmailClient client = new DefaultEmailClient(new SmtpMailTransport(plainConfig().build()))) {
            List<EmailResult> results = client.sendBatch(requests, BatchOptions.builder().parallelism(1).build());
            for (EmailResult result : results) Assert.assertTrue(result.getErrorMessage(), result.isSuccess());
        }
        Assert.assertEquals(6, server.messages().size());
        Assert.assertEquals(1, server.connections());
    }

    @Test
    public void invalidMessagesFailWithoutOpeningAConnection() {
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        try (MailSession session = transport.openSession()) {
            Assert.assertFalse(session.send(null).isSuccess());
            Assert.assertFalse(session.send(EmailRequest.builder().to("not an address").build()).isSuccess());
        }
        Assert.assertEquals(0, server.connections());
    }

    @Test
    public void unreadableAttachmentsDoNotOpenTheCircuit() {
        try (DefaultEmailClient client = DefaultEmailClient.builder(new SmtpMailTransport(plainConfig().build()))
                .retryPolicy(RetryPolicy.none()).build()) {
            EmailRequest broken = EmailRequest.builder().from("a@example.com").to("b@example.com")
                    .attachment(AttachmentSources.fromPath("/missing/file.pdf")).build();
            for (int i = 0; i < 10; i++) Assert.assertFalse(client.send(broken).isSuccess());
            Assert.assertFalse(client.isCircuitOpen());
            Assert.assertTrue(client.send(EmailRequest.builder().from("a@example.com").to("b@example.com")
                    .body(new PlainTextBody("ok")).build()).isSuccess());
        }
    }

    @Test
    public void nonAsciiCustomHeadersAreEncoded() throws Exception {
        SmtpMailTransport transport = new SmtpMailTransport(plainConfig().build());
        Assert.assertTrue(transport.send(EmailRequest.builder().from("a@example.com").to("b@example.com")
                .header("X-Campaign", "Promoción otoño").body(new PlainTextBody("ok")).build()).isSuccess());
        String raw = server.awaitMessage(5000);
        Assert.assertTrue(raw, raw.contains("X-Campaign: =?utf-8?"));
    }
}
