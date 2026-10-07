package es.construk.sendmail.smtp;

import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
import es.construk.sendmail.MailTransport;
import es.construk.sendmail.TrackingOptions;
import es.construk.sendmail.internal.SmtpSupport;
import es.construk.sendmail.internal.HeaderValidation;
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
import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Properties;
import java.util.Objects;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * SMTP transport implementation using jakarta.mail.
 */
public class SmtpMailTransport implements MailTransport {
    private static final String UTF_8 = "utf-8";
    private final SmtpConfig config;

    /**
     * Creates a transport with the provided SMTP configuration.
     *
     * @param config SMTP configuration
     */
    public SmtpMailTransport(SmtpConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public EmailResult send(EmailRequest request) {
        if (request == null) return EmailResult.failure("EmailRequest is required");
        List<AttachmentSource> sources = request.getAttachments();
        Transport transport = null;
        EmailResult result = null;
        Error fatalFailure = null;
        List<Throwable> cleanupErrors = new ArrayList<>();
        try {
            String from = resolveFrom(request);
            if (from == null) throw new MessagingException("From address is required");
            if (request.getTo().isEmpty() && request.getCc().isEmpty() && request.getBcc().isEmpty()) {
                throw new MessagingException("At least one recipient is required");
            }
            Properties props = SmtpSupport.properties(config);
            Session session = Session.getInstance(props, buildAuthenticator(config));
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
                message.setHeader(header.getKey(), header.getValue());
            }
            if (request.isRequestReadReceipt()) {
                message.setHeader("Disposition-Notification-To", from);
                message.setHeader("Return-Receipt-To", from);
            }
            applyBodyAndAttachments(message, request);
            // sendMessage() does not save MIME headers or generate Message-ID.
            message.saveChanges();
            transport = session.getTransport("smtp");
            connectTransport(transport, config.getHost(), config);
            transport.sendMessage(message, message.getAllRecipients());
            String response = extractServerResponse(transport);
            result = EmailResult.success(extractStatusCode(response), message.getMessageID(), response);
        } catch (Exception failure) {
            int status = transport == null ? 0 : extractStatusCode(extractServerResponse(transport));
            result = EmailResult.failure(status, "SMTP send failed: " + failure.getMessage(), failure);
        } catch (Error failure) {
            fatalFailure = failure;
        } finally {
            if (transport != null) {
                try { transport.close(); }
                catch (Exception cleanup) { cleanupErrors.add(cleanup); }
            }
            Set<AttachmentSource> closed = Collections.newSetFromMap(new IdentityHashMap<AttachmentSource, Boolean>());
            for (AttachmentSource source : sources) {
                if (closed.add(source)) {
                    try { source.close(); }
                    catch (Exception cleanup) { cleanupErrors.add(cleanup); }
                }
            }
        }
        if (fatalFailure != null) {
            for (Throwable cleanup : cleanupErrors) fatalFailure.addSuppressed(cleanup);
            throw fatalFailure;
        }
        for (Throwable cleanup : cleanupErrors) result = result.withCleanupError(cleanup);
        return result;
    }

    private void applyBodyAndAttachments(MimeMessage message, EmailRequest request)
            throws MessagingException, IOException {
        EmailBody body = request.getBody();
        if (request.getAttachments().isEmpty()) {
            applyBody(message, body, request.getTrackingOptions());
            return;
        }

        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart bodyPart = buildBodyPart(body, request.getTrackingOptions());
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

    private void applyBody(MimeMessage message, EmailBody body, TrackingOptions trackingOptions) throws MessagingException {
        if (body == null) {
            message.setText("", UTF_8);
            return;
        }
        if (body instanceof PlainTextBody) {
            message.setText(((PlainTextBody) body).getText(), UTF_8);
            return;
        }
        if (body instanceof HtmlBody) {
            String html = ((HtmlBody) body).getHtml();
            html = applyTracking(html, trackingOptions);
            message.setContent(html, "text/html; charset=" + UTF_8);
            return;
        }
        if (body instanceof AlternativeBody) {
            Multipart alternative = buildAlternativeMultipart((AlternativeBody) body, trackingOptions);
            message.setContent(alternative);
            return;
        }

        throw new MessagingException("Unsupported email body type");
    }

    private MimeBodyPart buildBodyPart(EmailBody body, TrackingOptions trackingOptions) throws MessagingException {
        MimeBodyPart part = new MimeBodyPart();
        if (body == null) {
            part.setText("", UTF_8);
            return part;
        }
        if (body instanceof PlainTextBody) {
            part.setText(((PlainTextBody) body).getText(), UTF_8);
            return part;
        }
        if (body instanceof HtmlBody) {
            String html = applyTracking(((HtmlBody) body).getHtml(), trackingOptions);
            part.setContent(html, "text/html; charset=" + UTF_8);
            return part;
        }
        if (body instanceof AlternativeBody) {
            Multipart alternative = buildAlternativeMultipart((AlternativeBody) body, trackingOptions);
            part.setContent(alternative);
            return part;
        }
        throw new MessagingException("Unsupported email body type");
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
        String joined = String.join(",", recipients);
        message.addRecipients(type, parseAddresses(joined));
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

    private void connectTransport(Transport transport, String host, SmtpConfig config) throws MessagingException {
        if (config.isAuth()) {
            transport.connect(host, config.getPort(), config.getUsername(), config.getPassword());
            return;
        }
        transport.connect(host, config.getPort(), null, null);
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

class AttachmentDataSource implements DataSource {
    private final AttachmentSource source;

    AttachmentDataSource(AttachmentSource source) {
        this.source = source;
    }

    @Override
    public java.io.InputStream getInputStream() throws IOException {
        return source.openStream();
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
