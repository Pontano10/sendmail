package es.construk.sendmail.smtp;

import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
import es.construk.sendmail.MailSession;
import es.construk.sendmail.MailTransport;
import es.construk.sendmail.TrackingOptions;
import es.construk.sendmail.internal.SmtpSupport;
import es.construk.sendmail.internal.HeaderValidation;
import es.construk.sendmail.internal.LocalFailure;
import es.construk.sendmail.attachment.AttachmentSource;
import es.construk.sendmail.body.AlternativeBody;
import es.construk.sendmail.body.EmailBody;
import es.construk.sendmail.body.HtmlBody;
import es.construk.sendmail.body.PlainTextBody;

import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.ContentDisposition;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.ParameterList;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.internet.MimePart;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * SMTP transport implementation using jakarta.mail. Thread-safe: every
 * {@link #send(EmailRequest)} uses its own connection, and every session
 * returned by {@link #openSession()} owns one connection that it reuses.
 */
public class SmtpMailTransport implements MailTransport {
    private static final String UTF_8 = "utf-8";
    private final SmtpConfig config;
    private final Session session;

    /**
     * Creates a transport with the provided SMTP configuration.
     *
     * @param config SMTP configuration
     */
    public SmtpMailTransport(SmtpConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.session = Session.getInstance(SmtpSupport.properties(config), buildAuthenticator(config));
    }

    /**
     * Sends one message over a dedicated connection.
     */
    @Override
    public EmailResult send(EmailRequest request) {
        try (SmtpSession single = new SmtpSession()) {
            return single.send(request);
        }
    }

    /**
     * Opens a session that keeps its connection between messages. It checks the
     * connection with NOOP before reuse, reconnects after any failed message and
     * after {@link SmtpConfig#getMaxMessagesPerConnection()} messages.
     */
    @Override
    public MailSession openSession() {
        return new SmtpSession();
    }

    /** One SMTP connection used sequentially. */
    private final class SmtpSession implements MailSession {
        private Transport transport;
        private int sentOnConnection;

        @Override
        public EmailResult send(EmailRequest request) {
            if (request == null) return EmailResult.failure("EmailRequest is required");
            MimeMessage message;
            try {
                message = buildMessage(request);
            } catch (Exception failure) {
                // The server was not contacted, so this must not count against it.
                return EmailResult.failure("SMTP send failed: " + failure.getMessage(),
                        new MessagePreparationException(failure));
            }
            boolean delivered = false;
            try {
                Transport connected = connection();
                connected.sendMessage(message, message.getAllRecipients());
                sentOnConnection++;
                delivered = true;
                String response = extractServerResponse(connected);
                return EmailResult.success(extractStatusCode(response), message.getMessageID(), response);
            } catch (Exception failure) {
                int status = transport == null ? 0 : extractStatusCode(extractServerResponse(transport));
                return EmailResult.failure(status, "SMTP send failed: " + failure.getMessage(), failure);
            } finally {
                // After a failure the protocol state is unknown; the next message reconnects.
                if (!delivered) disconnect();
            }
        }

        private Transport connection() throws MessagingException {
            if (transport != null && (sentOnConnection >= config.getMaxMessagesPerConnection() || !transport.isConnected())) {
                disconnect();
            }
            if (transport == null) {
                // Assigned before connecting so a rejected AUTH still exposes the server reply.
                transport = session.getTransport("smtp");
                sentOnConnection = 0;
                if (config.isAuth()) transport.connect(config.getHost(), config.getPort(), config.getUsername(), config.getPassword());
                else transport.connect(config.getHost(), config.getPort(), null, null);
            }
            return transport;
        }

        private void disconnect() {
            if (transport == null) return;
            try { transport.close(); }
            catch (MessagingException | RuntimeException ignored) { /* accepted mail stays accepted */ }
            transport = null;
            sentOnConnection = 0;
        }

        @Override
        public void close() {
            disconnect();
        }
    }

    private MimeMessage buildMessage(EmailRequest request) throws MessagingException, IOException {
        String from = resolveFrom(request);
        if (from == null) throw new MessagingException("From address is required");
        MimeMessage message = new MimeMessage(session);
        InternetAddress sender = new InternetAddress(from, true);
        sender.validate();
        if (sender.isGroup()) throw new MessagingException("From must be a single mailbox");
        encodePersonal(sender);
        message.setFrom(sender);
        String replyTo = resolveReplyTo(request);
        if (replyTo != null) message.setReplyTo(parseAddresses(replyTo));
        addRecipients(message, Message.RecipientType.TO, request.getTo());
        addRecipients(message, Message.RecipientType.CC, request.getCc());
        addRecipients(message, Message.RecipientType.BCC, request.getBcc());
        if (request.getSubject() != null) message.setSubject(request.getSubject(), UTF_8);
        for (Map.Entry<String, String> header : request.getHeaders().entrySet()) {
            // Headers must be 7-bit: encode non-ASCII values (RFC 2047) and fold long ones.
            String value = MimeUtility.encodeText(header.getValue(), UTF_8, null);
            message.setHeader(header.getKey(), MimeUtility.fold(header.getKey().length() + 2, value));
        }
        if (request.isRequestReadReceipt()) {
            message.setHeader("Disposition-Notification-To", from);
            message.setHeader("Return-Receipt-To", from);
        }
        applyBodyAndAttachments(message, request);
        // sendMessage() does not save MIME headers or generate Message-ID.
        message.saveChanges();
        return message;
    }

    private void applyBodyAndAttachments(MimeMessage message, EmailRequest request)
            throws MessagingException, IOException {
        if (request.getAttachments().isEmpty()) {
            fillPart(message, request.getBody(), request.getTrackingOptions());
            return;
        }

        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart bodyPart = new MimeBodyPart();
        fillPart(bodyPart, request.getBody(), request.getTrackingOptions());
        mixed.addBodyPart(bodyPart);

        for (AttachmentSource source : request.getAttachments()) {
            MimeBodyPart attachmentPart = new MimeBodyPart();
            DataSource dataSource = new AttachmentDataSource(source);
            attachmentPart.setDataHandler(new DataHandler(dataSource));
            String filename = safeFilename(source.getFilename());
            HeaderValidation.value(filename, "Attachment filename");
            String contentType = source.getContentType();
            HeaderValidation.value(contentType, "Attachment MIME type");
            ContentType type = new ContentType(contentType == null ? "application/octet-stream" : contentType);
            ParameterList typeParameters = type.getParameterList();
            if (typeParameters == null) {
                typeParameters = new ParameterList();
                type.setParameterList(typeParameters);
            }
            typeParameters.set("name", filename, UTF_8);
            attachmentPart.setHeader("Content-Type", type.toString());
            ParameterList dispositionParameters = new ParameterList();
            dispositionParameters.set("filename", filename, UTF_8);
            attachmentPart.setHeader("Content-Disposition", new ContentDisposition("attachment", dispositionParameters).toString());
            mixed.addBodyPart(attachmentPart);
        }

        message.setContent(mixed);
    }

    /** Fills a whole message or one body part; both are MimeParts. */
    private void fillPart(MimePart part, EmailBody body, TrackingOptions trackingOptions) throws MessagingException {
        if (body == null) {
            part.setText("", UTF_8);
        } else if (body instanceof PlainTextBody) {
            part.setText(((PlainTextBody) body).getText(), UTF_8);
        } else if (body instanceof HtmlBody) {
            part.setContent(applyTracking(((HtmlBody) body).getHtml(), trackingOptions), "text/html; charset=" + UTF_8);
        } else if (body instanceof AlternativeBody) {
            part.setContent(buildAlternativeMultipart((AlternativeBody) body, trackingOptions));
        } else {
            throw new MessagingException("Unsupported email body type");
        }
    }

    private Multipart buildAlternativeMultipart(AlternativeBody body, TrackingOptions trackingOptions) throws MessagingException {
        MimeMultipart alternative = new MimeMultipart("alternative");

        MimeBodyPart textPart = new MimeBodyPart();
        textPart.setText(body.getText(), UTF_8);
        alternative.addBodyPart(textPart);

        MimeBodyPart htmlPart = new MimeBodyPart();
        String html = applyTracking(body.getHtml(), trackingOptions);
        htmlPart.setContent(html, "text/html; charset=" + UTF_8);
        alternative.addBodyPart(htmlPart);

        return alternative;
    }

    private String applyTracking(String html, TrackingOptions tracking) {
        return SmtpSupport.applyTracking(html, tracking);
    }

    private InternetAddress[] parseAddresses(String addresses) throws MessagingException {
        InternetAddress[] parsed = InternetAddress.parse(addresses, true);
        if (parsed.length == 0) throw new MessagingException("Address list is empty");
        for (InternetAddress address : parsed) {
            if (address.isGroup()) throw new MessagingException("Recipient groups are not supported");
            address.validate();
            encodePersonal(address);
        }
        return parsed;
    }

    private void encodePersonal(InternetAddress address) throws MessagingException {
        if (address.getPersonal() != null) {
            try { address.setPersonal(address.getPersonal(), UTF_8); }
            catch (java.io.UnsupportedEncodingException impossible) {
                throw new MessagingException("UTF-8 is unavailable", impossible);
            }
        }
    }

    private void addRecipients(MimeMessage message, Message.RecipientType type, List<String> recipients)
            throws MessagingException {
        if (recipients == null || recipients.isEmpty()) {
            return;
        }
        // Each list element must be exactly one mailbox: a value such as
        // "victim@example.com,attacker@example.net" must not silently add recipients.
        java.util.List<InternetAddress> addresses = new java.util.ArrayList<>();
        for (String recipient : recipients) {
            InternetAddress[] parsed = parseAddresses(recipient);
            if (parsed.length != 1) throw new MessagingException("Each recipient must be a single address");
            addresses.add(parsed[0]);
        }
        message.addRecipients(type, addresses.toArray(new InternetAddress[0]));
    }

    private Authenticator buildAuthenticator(SmtpConfig config) {
        if (!config.isAuth()) {
            return null;
        }
        return new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(config.getUsername(), config.getPassword());
            }
        };
    }

    private String extractServerResponse(Transport transport) {
        if (transport instanceof org.eclipse.angus.mail.smtp.SMTPTransport) {
            return ((org.eclipse.angus.mail.smtp.SMTPTransport) transport).getLastServerResponse();
        }
        return null;
    }

    private int extractStatusCode(String response) {
        if (response == null) {
            return 0;
        }
        String[] parts = response.trim().split("\\s+", 2);
        if (parts.length == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String resolveFrom(EmailRequest request) {
        String from = safeTrim(request.getFrom());
        if (from != null) {
            return from;
        }
        return safeTrim(config.getDefaultFrom());
    }

    private String resolveReplyTo(EmailRequest request) {
        String replyTo = safeTrim(request.getReplyTo());
        if (replyTo != null) {
            return replyTo;
        }
        return safeTrim(config.getDefaultReplyTo());
    }

    private String safeTrim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String safeFilename(String filename) {
        if (filename == null || filename.trim().isEmpty()) {
            return "attachment";
        }
        return filename;
    }
}

/** A message that could not be built, for example because an attachment is unreadable. */
final class MessagePreparationException extends MessagingException implements LocalFailure {
    private static final long serialVersionUID = 1L;

    MessagePreparationException(Exception cause) {
        super(cause.getMessage(), cause);
    }
}

/** An attachment that could not be read; the server is not at fault. */
final class AttachmentReadException extends IOException implements LocalFailure {
    private static final long serialVersionUID = 1L;

    AttachmentReadException(IOException cause) {
        super(cause.getMessage(), cause);
    }
}

class AttachmentDataSource implements DataSource {
    private final AttachmentSource source;

    AttachmentDataSource(AttachmentSource source) {
        this.source = source;
    }

    @Override
    public java.io.InputStream getInputStream() throws IOException {
        // Depending on the mail library, attachments are read while building or while sending.
        java.io.InputStream stream;
        try {
            stream = source.openStream();
        } catch (IOException failure) {
            throw new AttachmentReadException(failure);
        }
        return new java.io.FilterInputStream(stream) {
            @Override
            public int read() throws IOException {
                try { return super.read(); }
                catch (IOException failure) { throw new AttachmentReadException(failure); }
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                try { return super.read(buffer, offset, length); }
                catch (IOException failure) { throw new AttachmentReadException(failure); }
            }
        };
    }

    @Override
    public java.io.OutputStream getOutputStream() {
        throw new UnsupportedOperationException("Read-only data source");
    }

    @Override
    public String getContentType() {
        String type = source.getContentType();
        return type == null ? "application/octet-stream" : type;
    }

    @Override
    public String getName() {
        String name = source.getFilename();
        return name == null ? "attachment" : name;
    }
}
