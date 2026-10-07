package es.construk.sendmail.demo;

import es.construk.sendmail.*;
import es.construk.sendmail.attachment.AttachmentSources;
import es.construk.sendmail.body.*;
import es.construk.sendmail.smtp.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Local SMTP demo. Environment variables override an optional UTF-8 .env file. */
public final class DemoApp {
    private DemoApp() { }

    /** @param args unused
     * @throws Exception if configuration, SMTP sending or cleanup fails */
    public static void main(String[] args) throws Exception {
        Map<String, String> values = loadDotEnv();
        String host = value(values, "SENDMAIL_SMTP_HOST", "localhost");
        int port = Integer.parseInt(value(values, "SENDMAIL_SMTP_PORT", "1025"));
        boolean auth = booleanValue(value(values, "SENDMAIL_SMTP_AUTH", "false"));
        String mode = value(values, "SENDMAIL_DEMO_MODE", "basic");
        if (!"basic".equalsIgnoreCase(mode) && !"all".equalsIgnoreCase(mode)) {
            throw new IllegalArgumentException("SENDMAIL_DEMO_MODE must be basic or all");
        }
        SmtpConfig config = SmtpConfig.builder().host(host).port(port).auth(auth)
                .username(value(values, "SENDMAIL_SMTP_USERNAME", null))
                .password(value(values, "SENDMAIL_SMTP_PASSWORD", null))
                .tlsMode(TlsMode.valueOf(value(values, "SENDMAIL_SMTP_TLS_MODE", "NONE").toUpperCase(Locale.ROOT)))
                .defaultFrom(value(values, "SENDMAIL_FROM", "no-reply@example.test")).build();
        String to = value(values, "SENDMAIL_TO", "recipient@example.test");
        List<Path> files = new ArrayList<>();
        try (EmailClient client = new DefaultEmailClient(new SmtpMailTransport(config))) {
            Path first = Files.createTempFile("sendmail-demo-", ".txt"); files.add(first);
            Files.write(first, "demo attachment ñ".getBytes(StandardCharsets.UTF_8));
            Path second = Files.createTempFile("sendmail-demo-", ".log"); files.add(second);
            Files.write(second, "second attachment".getBytes(StandardCharsets.UTF_8));
            send(client, "html-with-attachment", EmailRequest.builder().to(to).subject("Demo con adjunto")
                    .body(new HtmlBody("<html><body>cuerpo ñ</body></html>"))
                    .attachment(AttachmentSources.fromFile(first.toFile())).build());
            send(client, "html", EmailRequest.builder().to(to).subject("Demo HTML")
                    .body(new HtmlBody("<html><body>cuerpo</body></html>")).build());
            if ("all".equalsIgnoreCase(mode)) {
                send(client, "plain", EmailRequest.builder().to(to).subject("Texto plano")
                        .body(new PlainTextBody("cuerpo en texto plano")).build());
                send(client, "alternative", EmailRequest.builder().to(to).subject("Texto y HTML")
                        .body(new AlternativeBody("texto alternativo", "<b>html alternativo</b>")).build());
                send(client, "cc-bcc", EmailRequest.builder().to(to).cc(to).bcc(to).subject("CC y BCC")
                        .body(new PlainTextBody("cc y bcc")).requestReadReceipt(true).build());
                send(client, "multiple-attachments", EmailRequest.builder().to(to).subject("Adjuntos múltiples")
                        .body(new PlainTextBody("dos adjuntos")).attachment(AttachmentSources.fromFile(first.toFile()))
                        .attachment(AttachmentSources.fromFile(second.toFile())).build());
            }
        } finally {
            IOException cleanup = null;
            for (Path file : files) {
                try { Files.deleteIfExists(file); }
                catch (IOException failure) {
                    if (cleanup == null) cleanup = failure; else cleanup.addSuppressed(failure);
                }
            }
            if (cleanup != null) throw cleanup;
        }
    }

    private static Map<String, String> loadDotEnv() throws IOException {
        Path file = Paths.get(".env");
        Map<String, String> values = new LinkedHashMap<>();
        if (!Files.exists(file)) return values;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                int equals = trimmed.indexOf('=');
                if (equals < 1) throw new IOException("Invalid .env entry");
                String key = trimmed.substring(0, equals).trim();
                String value = trimmed.substring(equals + 1).trim();
                if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1);
                }
                values.put(key, value);
            }
        }
        return values;
    }

    private static String value(Map<String, String> values, String name, String fallback) {
        String value = System.getenv(name);
        if (value == null) value = values.get(name);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static boolean booleanValue(String value) {
        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value) || "0".equals(value) || "no".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException("Invalid SENDMAIL_SMTP_AUTH value");
    }

    private static void send(EmailClient client, String label, EmailRequest request) {
        EmailResult result = client.send(request);
        System.out.println("[" + label + "] accepted=" + result.isSuccess() + " id=" + result.getMessageId()
                + " status=" + result.getStatusCode() + " cleanupErrors=" + result.getCleanupErrors().size());
        if (!result.isSuccess()) throw new EmailException(result.getErrorMessage(), result.getCause());
    }
}
