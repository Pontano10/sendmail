package es.construk.sendmail.smtp;

import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import es.construk.sendmail.*;
import es.construk.sendmail.attachment.*;
import es.construk.sendmail.body.*;
import org.junit.*;
import static org.junit.Assert.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class SmtpContractsTest {
    private GreenMail server;
    private Thread.UncaughtExceptionHandler previousHandler;
    @Before public void start() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
            // GreenMail's connection threads ("smtp:..."/"smtps:...") report the connections that the
            // negative tests abort on purpose: rejected certificates and DATA cut short by a failing source.
            if (thread.getName().startsWith("smtp")) return;
            if (previousHandler != null) previousHandler.uncaughtException(thread, failure);
            else {
                System.err.print("Exception in thread \"" + thread.getName() + "\" ");
                failure.printStackTrace();
            }
        });
        server = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
        server.withConfiguration(GreenMailConfiguration.aConfig().withDisabledAuthentication());
        server.start();
    }
    @After public void stop() {
        server.stop();
        Thread.setDefaultUncaughtExceptionHandler(previousHandler);
    }
    private SmtpConfig.Builder config() {
        return SmtpConfig.builder().host("127.0.0.1").port(server.getSmtp().getPort())
                .auth(false).tlsMode(TlsMode.NONE).defaultFrom("sender@example.test").connectionTimeoutMs(1000).readTimeoutMs(1000).writeTimeoutMs(1000);
    }
    private EmailRequest.Builder request() { return EmailRequest.builder().to("recipient@example.test"); }
    private MimeMessage send(EmailRequest request) throws Exception {
        EmailResult result = new SmtpMailTransport(config().build()).send(request);
        assertTrue(result.getErrorMessage(), result.isSuccess());
        assertEquals(250, result.getStatusCode());
        assertNotNull(result.getMessageId());
        MimeMessage received = server.getReceivedMessages()[0];
        assertEquals(result.getMessageId(), received.getMessageID());
        assertNotNull(received.getSentDate());
        return received;
    }

    @Test public void unicodeAndEnvelopeAddressesSurviveSerialization() throws Exception {
        send(request().from("España 合同 <override@example.test>").replyTo("日本 <reply@example.test>")
                .cc("copy@example.test").bcc("hidden@example.test").subject("España ñ € 😀")
                .body(new PlainTextBody("cuerpo ñ € 😀")).header("X-Correlation-Id", "123").requestReadReceipt(true).build());
        MimeMessage received = server.getReceivedMessages()[0];
        assertEquals("España ñ € 😀", received.getSubject());
        assertEquals("cuerpo ñ € 😀", received.getContent().toString().trim());
        assertEquals("override@example.test", ((InternetAddress) received.getFrom()[0]).getAddress());
        assertEquals("España 合同", ((InternetAddress) received.getFrom()[0]).getPersonal());
        assertEquals("reply@example.test", ((InternetAddress) received.getReplyTo()[0]).getAddress());
        assertEquals("日本", ((InternetAddress) received.getReplyTo()[0]).getPersonal());
        assertNull(received.getHeader("Bcc"));
        assertEquals("123", received.getHeader("X-Correlation-Id", null));
        assertNotNull(received.getHeader("Disposition-Notification-To"));
        assertNotNull(received.getHeader("Return-Receipt-To"));
        assertEquals(3, server.getReceivedMessages().length);
    }

    @Test public void alternativeBodyAndBinaryAttachmentHaveCorrectMimeStructure() throws Exception {
        byte[] bytes = {0, 1, 2, (byte) 255};
        MimeMessage received = send(request().body(new AlternativeBody("plain ñ", "<b>html ñ</b>"))
                .attachment(AttachmentSources.fromBytes(bytes, "informe-ñ-合同.pdf", "application/pdf; x-test=preserved")).build());
        assertTrue(received.isMimeType("multipart/mixed"));
        Multipart mixed = (Multipart) received.getContent();
        assertEquals(2, mixed.getCount());
        assertTrue(mixed.getBodyPart(0).isMimeType("multipart/alternative"));
        Multipart alternative = (Multipart) mixed.getBodyPart(0).getContent();
        assertEquals("plain ñ", alternative.getBodyPart(0).getContent());
        assertEquals("<b>html ñ</b>", alternative.getBodyPart(1).getContent());
        assertEquals("attachment", mixed.getBodyPart(1).getDisposition());
        assertEquals("informe-ñ-合同.pdf", MimeUtility.decodeText(mixed.getBodyPart(1).getFileName()));
        ContentType attachmentType = new ContentType(mixed.getBodyPart(1).getContentType());
        assertEquals("informe-ñ-合同.pdf", attachmentType.getParameter("name"));
        assertEquals("preserved", attachmentType.getParameter("x-test"));
        try (InputStream input = mixed.getBodyPart(1).getInputStream()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[16]; int read;
            while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            assertArrayEquals(bytes, output.toByteArray());
        }
    }

    @Test public void htmlPlainEmptyAndAlternativeBodiesWorkWithAndWithoutAttachments() throws Exception {
        EmailBody[] bodies = {null, new PlainTextBody("plain"), new HtmlBody("<body>html</body>"),
                new AlternativeBody("plain", "html")};
        for (EmailBody body : bodies) {
            for (boolean attach : new boolean[]{false, true}) {
                EmailRequest.Builder builder = request().body(body).tracking(TrackingOptions.disabled());
                if (attach) builder.attachment(AttachmentSources.fromBytes(new byte[0], null, null));
                assertTrue(new SmtpMailTransport(config().build()).send(builder.build()).isSuccess());
            }
        }
        assertEquals(8, server.getReceivedMessages().length);
    }

    @Test public void malformedAddressesAndUnsupportedBodyFailWithCauseAndNeverCloseSources() {
        AtomicInteger closes = new AtomicInteger();
        AttachmentSource source = source(closes, false, false);
        SmtpMailTransport transport = new SmtpMailTransport(config().build());
        assertThrows(EmailValidationException.class, () -> EmailRequest.builder().build());
        for (EmailRequest invalid : Arrays.asList(null,
                request().from("invalid").build(), request().to("invalid").build(),
                request().from("group: user@example.test;").build(),
                request().replyTo("invalid").build(),
                request().to("group: user@example.test;").build(),
                request().body(() -> BodyType.PLAIN).attachment(source).build(),
                request().body(() -> BodyType.PLAIN).build())) {
            EmailResult result = transport.send(invalid);
            assertFalse(result.isSuccess());
        }
        assertEquals(0, closes.get());
        assertEquals(0, server.getReceivedMessages().length);
        assertThrows(NullPointerException.class, () -> new SmtpMailTransport(null));
        EmailResult missingFrom = new SmtpMailTransport(config().defaultFrom(null).build()).send(request().build());
        assertFalse(missingFrom.isSuccess()); assertNotNull(missingFrom.getCause());
    }

    @Test public void oneSourceCanBeSharedAndResentBecauseTheTransportNeverClosesIt() throws Exception {
        AtomicInteger closes = new AtomicInteger();
        AttachmentSource source = source(closes, false, true);
        EmailRequest shared = request().attachment(source).attachment(source).build();
        SmtpMailTransport transport = new SmtpMailTransport(config().build());
        try (MailSession session = transport.openSession()) {
            assertTrue(session.send(shared).isSuccess());
            assertTrue(session.send(shared).isSuccess());
        }
        assertTrue(transport.send(shared).isSuccess());
        assertEquals(0, closes.get());
        assertEquals(3, server.getReceivedMessages().length);
        Multipart mixed = (Multipart) server.getReceivedMessages()[2].getContent();
        assertEquals(3, mixed.getCount());
    }

    @Test public void brokenStreamsAndBadAttachmentMetadataFailAndCloseSources() {
        AtomicInteger closes = new AtomicInteger();
        AttachmentSource broken = source(closes, true, true);
        EmailResult failure = new SmtpMailTransport(config().build()).send(request().attachment(broken).build());
        assertFalse(failure.isSuccess()); assertNotNull(failure.getCause());
        assertEquals(0, closes.get());
        for (AttachmentSource invalid : Arrays.asList(
                AttachmentSources.fromBytes(new byte[0], "bad\r\nname", null),
                AttachmentSources.fromBytes(new byte[0], "name", "text/plain\r\nX-Injected: yes"))) {
            assertFalse(new SmtpMailTransport(config().build()).send(request().attachment(invalid).build()).isSuccess());
        }
    }

    @Test public void usernameDoesNotForceAuthenticationWhenExplicitlyDisabled() {
        EmailResult result = new SmtpMailTransport(config().username("unused").password("unused").auth(false).build())
                .send(request().build());
        assertTrue(result.getErrorMessage(), result.isSuccess());
    }

    @Test public void fatalSourceErrorsPropagateUnchangedWithoutClosingTheSource() {
        AtomicInteger closes = new AtomicInteger();
        AssertionError fatal = new AssertionError("fatal source failure");
        AttachmentSource source = new AttachmentSource() {
            public String getFilename() { return "broken.bin"; }
            public String getContentType() { return "application/octet-stream"; }
            public InputStream openStream() { throw fatal; }
            public void close() throws IOException { closes.incrementAndGet(); throw new IOException("cleanup failure"); }
        };
        AssertionError actual = assertThrows(AssertionError.class, () ->
                new SmtpMailTransport(config().build()).send(request().attachment(source).build()));
        assertSame(fatal, actual);
        assertEquals(0, closes.get());
    }

    @Test public void authenticationWorksAndWrongPasswordRetainsFailure() {
        server.stop();
        server = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
        server.setUser("recipient@example.test", "smtp-user", "test-password");
        server.start();
        EmailResult result = new SmtpMailTransport(config().auth(true).allowInsecureAuthentication(true).username("smtp-user").password("test-password").build())
                .send(request().build());
        assertTrue(result.getErrorMessage(), result.isSuccess());
        EmailResult rejected = new SmtpMailTransport(config().auth(true).allowInsecureAuthentication(true).username("smtp-user").password("wrong").build())
                .send(request().build());
        assertFalse(rejected.isSuccess()); assertNotNull(rejected.getCause()); assertTrue(rejected.getStatusCode() >= 400);
    }

    @Test public void startTlsCannotDowngradeToClearTextAndUntrustedSslIsRejected() throws Exception {
        EmailResult rejected = new SmtpMailTransport(config().tlsMode(TlsMode.STARTTLS).build()).send(request().build());
        // GreenMail does not advertise STARTTLS; required TLS must never fall back to plaintext.
        assertFalse(rejected.isSuccess()); assertNotNull(rejected.getCause());
        server.stop();
        server = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS));
        server.withConfiguration(GreenMailConfiguration.aConfig().withDisabledAuthentication()); server.start();
        SmtpConfig ssl = SmtpConfig.builder().host("127.0.0.1").port(server.getSmtps().getPort()).auth(false)
                .defaultFrom("sender@example.test").tlsMode(TlsMode.SSL).connectionTimeoutMs(1000).readTimeoutMs(1000).build();
        EmailResult sslResult = new SmtpMailTransport(ssl).send(request().build());
        assertFalse(sslResult.isSuccess()); assertNotNull(sslResult.getCause());
    }

    @Test public void directBccOnlyAndParallelSendsKeepIndependentMessages() throws Exception {
        SmtpMailTransport transport = new SmtpMailTransport(config().defaultReplyTo("default-reply@example.test").build());
        assertTrue(transport.send(EmailRequest.builder().bcc("hidden@example.test").build()).isSuccess());
        try (DefaultEmailClient client = new DefaultEmailClient(transport)) {
            List<EmailRequest> requests = new ArrayList<>();
            for (int i = 0; i < 12; i++) requests.add(request().subject("parallel-" + i).build());
            List<EmailResult> results = client.sendBatch(requests, BatchOptions.builder().parallelism(3).build());
            Set<String> ids = new HashSet<>();
            for (EmailResult result : results) { assertTrue(result.getErrorMessage(), result.isSuccess()); ids.add(result.getMessageId()); }
            assertEquals(12, ids.size());
        }
        assertEquals(13, server.getReceivedMessages().length);
    }

    @Test public void sslChecksIdentityAndPermitsExplicitTestCertificateOverrides() {
        server.stop();
        server = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS));
        server.withConfiguration(GreenMailConfiguration.aConfig().withDisabledAuthentication());
        server.start();
        SmtpConfig.Builder ssl = SmtpConfig.builder().host("localhost").port(server.getSmtps().getPort()).auth(false)
                .defaultFrom("sender@example.test").tlsMode(TlsMode.SSL).connectionTimeoutMs(1000).readTimeoutMs(1000)
                .property("mail.smtp.ssl.trust", "localhost");
        assertFalse(new SmtpMailTransport(ssl.build()).send(request().build()).isSuccess());
        // GreenMail's bundled certificate CN is not localhost. Override only for this sandbox.
        EmailResult result = new SmtpMailTransport(ssl.property("mail.smtp.ssl.checkserveridentity", "false").build())
                .send(request().build());
        assertTrue(result.getErrorMessage(), result.isSuccess());
    }

    @Test public void aSilentSmtpServerHonorsTheReadTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService listener = Executors.newSingleThreadExecutor();
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            Future<?> accepted = listener.submit(() -> {
                try (Socket connection = socket.accept()) { release.await(5, TimeUnit.SECONDS); }
                catch (Exception failure) { throw new RuntimeException(failure); }
            });
            EmailResult result = new SmtpMailTransport(config().port(socket.getLocalPort()).readTimeoutMs(200).build())
                    .send(request().build());
            assertFalse(result.isSuccess());
            Throwable cause = result.getCause();
            while (cause != null && !(cause instanceof SocketTimeoutException)) cause = cause.getCause();
            assertNotNull("Expected a retained socket timeout cause", cause);
            release.countDown();
            accepted.get(2, TimeUnit.SECONDS);
        } finally { release.countDown(); listener.shutdownNow(); }
    }

    @Test public void attachmentDataSourceIsReadOnlyAndHasSafeDefaults() throws Exception {
        AttachmentSource emptyMetadata = source(new AtomicInteger(), false, false);
        AttachmentDataSource data = new AttachmentDataSource(emptyMetadata);
        assertEquals("attachment", data.getName()); assertEquals("application/octet-stream", data.getContentType());
        assertThrows(UnsupportedOperationException.class, data::getOutputStream);
        try (InputStream stream = data.getInputStream()) { assertEquals(1, stream.read()); }
    }

    private AttachmentSource source(AtomicInteger closes, boolean broken, boolean cleanupFailure) {
        return new AttachmentSource() {
            public String getFilename() { return null; }
            public String getContentType() { return null; }
            public InputStream openStream() throws IOException {
                if (broken) throw new IOException("source failed");
                return new ByteArrayInputStream(new byte[]{1, 2});
            }
            public void close() throws IOException { closes.incrementAndGet(); if (cleanupFailure) throw new IOException("cleanup failed"); }
        };
    }
}
