package es.construk.sendmail;

import org.junit.Test;
import static org.junit.Assert.*;
import es.construk.sendmail.attachment.*;
import es.construk.sendmail.body.*;
import es.construk.sendmail.internal.SmtpSupport;
import es.construk.sendmail.smtp.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class RequestContractsTest {
    @Test public void secureSmtpDefaultsRejectPlaintextAuthenticationUnlessExplicitlyAllowed() {
        SmtpConfig secured = SmtpConfig.builder().host("host").username("user").password("test-password").build();
        assertEquals(TlsMode.STARTTLS, secured.getTlsMode());
        assertFalse(secured.isAllowInsecureAuthentication());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host")
                .username("user").password("test-password").tlsMode(TlsMode.NONE).build());
        SmtpConfig sandbox = SmtpConfig.builder().host("localhost").username("test-user").password("test-password")
                .tlsMode(TlsMode.NONE).allowInsecureAuthentication(true).build();
        assertTrue(sandbox.isAllowInsecureAuthentication());
        assertEquals("true", SmtpSupport.properties(sandbox).getProperty("mail.smtp.auth"));
        assertEquals("true", SmtpSupport.properties(secured).getProperty("mail.smtp.starttls.required"));
    }
    @Test public void requestsSnapshotBuilderListsAndMaps() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Test", "one");
        EmailRequest.Builder builder = EmailRequest.builder().from("sender@example.test").replyTo("reply@example.test")
                .to(Arrays.asList(null, "", "one@example.test")).to((String[]) null)
                .cc("copy@example.test", null).cc((List<String>) null)
                .bcc(Arrays.asList("hidden@example.test", " ")).bcc((String[]) null)
                .subject("ñ").body(new HtmlBody("html")).headers(headers).header("X-Other", "two")
                .attachments(Arrays.asList(null, AttachmentSources.fromBytes(new byte[]{1}, "one", null)))
                .attachment(null).attachments(null).requestReadReceipt(true).tracking(TrackingOptions.disabled());
        EmailRequest first = builder.build();
        builder.to("two@example.test").cc(Arrays.asList("other@example.test")).bcc("other@example.test");
        headers.put("X-Test", "changed");
        assertEquals(Collections.singletonList("one@example.test"), first.getTo());
        assertEquals("one", first.getHeaders().get("X-Test"));
        assertEquals(1, first.getAttachments().size());
        assertTrue(first.isRequestReadReceipt());
        assertFalse(first.getTrackingOptions().isEnabled());
        assertEquals("ñ", first.getSubject());
        assertEquals("sender@example.test", first.getFrom());
        assertEquals("reply@example.test", first.getReplyTo());
        assertThrows(UnsupportedOperationException.class, () -> first.getTo().clear());
        assertThrows(UnsupportedOperationException.class, () -> first.getHeaders().clear());
    }

    private static EmailRequest.Builder valid() { return EmailRequest.builder().to("valid@example.test"); }

    @Test public void requestsNeedAtLeastOneRecipient() {
        assertThrows(EmailValidationException.class, () -> EmailRequest.builder().subject("none").build());
        assertThrows(EmailValidationException.class, () -> EmailRequest.builder().to("", " ").cc((String) null).build());
        assertEquals(1, EmailRequest.builder().bcc("hidden@example.test").build().getBcc().size());
    }

    @Test public void headerInjectionAndReservedHeadersAreRejected() {
        for (String value : Arrays.asList("x\rBcc: hidden@example.test", "x\ny", "x\0y")) {
            assertThrows(EmailValidationException.class, () -> valid().subject(value).build());
            assertThrows(EmailValidationException.class, () -> valid().from(value).build());
            assertThrows(EmailValidationException.class, () -> valid().replyTo(value).build());
            assertThrows(EmailValidationException.class, () -> EmailRequest.builder().to(value).build());
            assertThrows(EmailValidationException.class, () -> valid().cc(value).build());
            assertThrows(EmailValidationException.class, () -> valid().bcc(value).build());
            assertThrows(EmailValidationException.class, () -> valid().header("X-Test", value).build());
        }
        for (String name : Arrays.asList("Bcc", "FROM", "Content-Type", "Subject", "Bad:Name", "", "Bad Name")) {
            assertThrows(EmailValidationException.class, () -> valid().header(name, "value").build());
        }
        Map<String, String> invalid = new HashMap<>();
        invalid.put(null, "value");
        assertThrows(EmailValidationException.class, () -> valid().headers(invalid).build());
        invalid.clear(); invalid.put("X-Test", null);
        assertThrows(EmailValidationException.class, () -> valid().headers(invalid).build());
        valid().header("X-Test", null).header(null, "x").headers(null).build();
    }

    @Test public void byteAttachmentsAreDefensiveAndReopenable() throws Exception {
        byte[] bytes = {1, 2};
        AttachmentSource source = AttachmentSources.fromBytes(bytes, null, null);
        bytes[0] = 9;
        assertEquals("attachment", source.getFilename());
        assertEquals("application/octet-stream", source.getContentType());
        try (InputStream first = source.openStream(); InputStream second = source.openStream()) {
            assertEquals(1, first.read()); assertEquals(1, second.read());
        }
        source.close();
        assertThrows(IllegalArgumentException.class, () -> AttachmentSources.fromBytes(null, "x", null));
    }

    @Test public void fileAndStreamSourcesPreserveFilesAndReportInvalidSuppliers() throws Exception {
        Path file = Files.createTempFile("sendmail-contract-", ".txt");
        try {
            Files.write(file, new byte[]{3});
            AttachmentSource[] sources = {AttachmentSources.fromFile(file.toFile()),
                    AttachmentSources.fromFile(file.toFile(), "text/plain"),
                    AttachmentSources.fromPath(file.toString()), AttachmentSources.fromPath(file.toString(), "text/plain")};
            for (AttachmentSource source : sources) {
                try (InputStream stream = source.openStream()) { assertEquals(3, stream.read()); }
                assertEquals(file.getFileName().toString(), source.getFilename());
                assertNotNull(source.getContentType());
                source.close();
                assertTrue(Files.exists(file));
            }
            assertEquals(file.toFile(), ((FileAttachmentSource) sources[0]).getFile());
        } finally { Files.delete(file); }
        assertThrows(IOException.class, () -> AttachmentSources.fromPath(file.toString()).openStream());
        assertThrows(IllegalArgumentException.class, () -> AttachmentSources.fromFile(null));
        assertThrows(IllegalArgumentException.class, () -> AttachmentSources.fromStream(null, "x", null));
        AttachmentSource missing = AttachmentSources.fromStream(() -> null, null, null);
        assertThrows(IOException.class, missing::openStream);
        assertEquals("attachment", missing.getFilename());
        assertEquals("application/octet-stream", missing.getContentType());
        AttachmentSource stream = AttachmentSources.fromStream(() -> new ByteArrayInputStream(new byte[]{4}), "data", "text/plain");
        try (InputStream input = stream.openStream()) { assertEquals(4, input.read()); }
        assertEquals("data", stream.getFilename()); assertEquals("text/plain", stream.getContentType());
    }

    @Test public void smtpConfigHonorsAuthFalseAndSnapshotsProperties() {
        Map<String, String> properties = new HashMap<>(); properties.put("mail.smtp.ssl.protocols", "TLSv1.2");
        SmtpConfig config = SmtpConfig.builder().host(" smtp.example.test ").port(587).username("unused").password("secret")
                .auth(false).tlsMode(TlsMode.STARTTLS).debug(true).defaultFrom("from@example.test").defaultReplyTo("reply@example.test")
                .connectionTimeoutMs(100).readTimeoutMs(200).writeTimeoutMs(300).properties(properties).property("extra", "yes").build();
        properties.put("extra", "changed");
        assertFalse(config.isAuth()); assertEquals("smtp.example.test", config.getHost()); assertEquals(587, config.getPort());
        assertEquals("unused", config.getUsername()); assertEquals("secret", config.getPassword());
        assertEquals("from@example.test", config.getDefaultFrom()); assertEquals("reply@example.test", config.getDefaultReplyTo());
        Properties result = SmtpSupport.properties(config);
        assertEquals("false", result.getProperty("mail.smtp.auth"));
        assertEquals("true", result.getProperty("mail.smtp.starttls.required"));
        assertEquals("true", result.getProperty("mail.smtp.ssl.checkserveridentity"));
        assertEquals("TLSv1.2", result.getProperty("mail.smtp.ssl.protocols"));
        assertEquals("yes", result.getProperty("extra"));
        assertEquals("true", result.getProperty("mail.debug"));
        assertEquals("true", SmtpSupport.properties(SmtpConfig.builder().host("host").auth(false).tlsMode(TlsMode.SSL).build()).getProperty("mail.smtp.ssl.enable"));
        assertEquals("false", SmtpSupport.properties(SmtpConfig.builder().host("host").auth(false).tlsMode(null).build()).getProperty("mail.smtp.ssl.enable"));
        assertThrows(UnsupportedOperationException.class, () -> config.getProperties().clear());
    }

    @Test public void smtpConfigurationFailsBeforeNetworkForInvalidValues() {
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().auth(false).build());
        for (int port : new int[]{0, -1, 65536}) {
            assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).port(port).build());
        }
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").build());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").username(" ").password("x").build());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").username("u").build());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).connectionTimeoutMs(0).build());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).readTimeoutMs(0).build());
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).writeTimeoutMs(0).build());
        Map<String, String> invalid = new HashMap<>(); invalid.put("x", null);
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).properties(invalid).build());
        invalid.clear(); invalid.put(null, "x");
        assertThrows(IllegalArgumentException.class, () -> SmtpConfig.builder().host("host").auth(false).properties(invalid).build());
        SmtpSupport.properties(SmtpConfig.builder().host("host").auth(false).property("mail.smtp.ssl.checkserveridentity", "false")
                .property(null, "x").property("x", null).properties(null).build());
    }

    @Test public void trackingPixelGoesBeforeTheClosingBodyEvenWhenLowerCasingChangesLength() {
        TrackingOptions options = TrackingOptions.builder().pixelUrl("https://example.test/p").build();
        // U+0130 lower-cases to two chars, which used to shift the insertion point into "</body>".
        String html = SmtpSupport.applyTracking("<html><body>\u0130\u0130\u0130</BODY></html>", options);
        assertTrue(html, html.indexOf("tracking-pixel") < html.indexOf("</BODY>"));
        assertTrue(html, html.endsWith("</BODY></html>"));
    }

    @Test public void trackingUrlsAreValidatedEncodedAndEscaped() {
        TrackingOptions options = TrackingOptions.builder().pixelUrl("https://example.test/pixel?x=1#fragment").param("a", "ñ&").build();
        String html = SmtpSupport.applyTracking("<HTML><BODY>x</BODY></HTML>", options);
        assertTrue(html.contains("?x=1&amp;a=%C3%B1%26#fragment"));
        assertTrue(html.indexOf("tracking-pixel") < html.indexOf("</BODY>"));
        assertEquals("x", SmtpSupport.applyTracking("x", TrackingOptions.disabled()));
        assertEquals("x", SmtpSupport.applyTracking("x", null));
        assertNull(SmtpSupport.applyTracking(null, options));
        assertTrue(SmtpSupport.applyTracking("x", TrackingOptions.builder().pixelUrl("https://example.test/p?").param("x", "1").build()).contains("p?x=1"));
        assertTrue(SmtpSupport.applyTracking("x", TrackingOptions.builder().pixelUrl("https://example.test/p").build()).contains("https://example.test/p"));
        for (String url : Arrays.asList("javascript:alert(1)", "/relative", "https://user:pass@example.test/p", "http://", "https://bad host/p")) {
            assertThrows(EmailValidationException.class, () -> TrackingOptions.builder().pixelUrl(url).build());
        }
        Map<String, String> invalid = new HashMap<>(); invalid.put("x", null);
        assertThrows(EmailValidationException.class, () -> TrackingOptions.builder().params(invalid).build());
        assertFalse(TrackingOptions.builder().pixelUrl(" ").params(null).param(null, "x").param("x", null).build().isEnabled());
    }

    @Test public void bodyTypesAndExceptionCausesAreRetained() {
        assertEquals("", new PlainTextBody(null).getText());
        assertEquals("", new HtmlBody(null).getHtml());
        assertEquals("", new AlternativeBody(null, null).getText());
        assertEquals("", new AlternativeBody(null, null).getHtml());
        assertEquals(BodyType.PLAIN, new PlainTextBody("text").getType());
        assertEquals(BodyType.HTML, new HtmlBody("html").getType());
        assertEquals(BodyType.ALTERNATIVE, new AlternativeBody("text", "html").getType());
        assertEquals("text", new PlainTextBody("text").getText());
        assertEquals("html", new HtmlBody("html").getHtml());
        AlternativeBody alternative = new AlternativeBody("text", "html");
        assertEquals("text", alternative.getText()); assertEquals("html", alternative.getHtml());
        Exception cause = new Exception();
        assertSame(cause, new EmailException("message", cause).getCause());
        assertEquals("message", new EmailException("message").getMessage());
    }
}
