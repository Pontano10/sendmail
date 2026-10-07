package es.construk.sendmail.smtp;

import es.construk.sendmail.DefaultEmailClient;
import es.construk.sendmail.EmailClient;
import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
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
}
