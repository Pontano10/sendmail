package es.construk.sendmail;

import es.construk.sendmail.attachment.AttachmentSource;
import es.construk.sendmail.body.EmailBody;
import es.construk.sendmail.internal.HeaderValidation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable email request with recipients, body, headers and attachments.
 * Attachment sources are referenced, not owned: whoever creates a source that
 * holds resources closes it after the last send or retry that uses it.
 */
public final class EmailRequest {
    private final String from;
    private final String replyTo;
    private final List<String> to;
    private final List<String> cc;
    private final List<String> bcc;
    private final String subject;
    private final EmailBody body;
    private final List<AttachmentSource> attachments;
    private final Map<String, String> headers;
    private final TrackingOptions trackingOptions;
    private final boolean requestReadReceipt;

    private EmailRequest(Builder builder) {
        this.from = builder.from;
        this.replyTo = builder.replyTo;
        this.to = Collections.unmodifiableList(new ArrayList<>(builder.to));
        this.cc = Collections.unmodifiableList(new ArrayList<>(builder.cc));
        this.bcc = Collections.unmodifiableList(new ArrayList<>(builder.bcc));
        this.subject = builder.subject;
        this.body = builder.body;
        this.attachments = Collections.unmodifiableList(new ArrayList<>(builder.attachments));
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(builder.headers));
        this.trackingOptions = builder.trackingOptions;
        this.requestReadReceipt = builder.requestReadReceipt;
    }

    /**
     * Creates a new EmailRequest builder.
     *
     * @return builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return from address or null if not set
     */
    public String getFrom() {
        return from;
    }

    /**
     * @return reply-to address or null if not set
     */
    public String getReplyTo() {
        return replyTo;
    }

    /**
     * @return immutable list of primary recipients
     */
    public List<String> getTo() {
        return to;
    }

    /**
     * @return immutable list of cc recipients
     */
    public List<String> getCc() {
        return cc;
    }

    /**
     * @return immutable list of bcc recipients
     */
    public List<String> getBcc() {
        return bcc;
    }

    /**
     * @return subject or null if not set
     */
    public String getSubject() {
        return subject;
    }

    /**
     * @return email body or null if not set
     */
    public EmailBody getBody() {
        return body;
    }

    /**
     * @return immutable list of attachments
     */
    public List<AttachmentSource> getAttachments() {
        return attachments;
    }

    /**
     * @return immutable headers map
     */
    public Map<String, String> getHeaders() {
        return headers;
    }

    /**
     * @return tracking options or null if not set
     */
    public TrackingOptions getTrackingOptions() {
        return trackingOptions;
    }

    /**
     * @return true if read receipts should be requested
     */
    public boolean isRequestReadReceipt() {
        return requestReadReceipt;
    }

    /**
     * Builder for EmailRequest.
     */
    public static final class Builder {
        private String from;
        private String replyTo;
        private final List<String> to = new ArrayList<>();
        private final List<String> cc = new ArrayList<>();
        private final List<String> bcc = new ArrayList<>();
        private String subject;
        private EmailBody body;
        private final List<AttachmentSource> attachments = new ArrayList<>();
        private final Map<String, String> headers = new LinkedHashMap<>();
        private TrackingOptions trackingOptions;
        private boolean requestReadReceipt;

        /**
         * Sets the from address for this request.
         *
         * @param from from address
         * @return this builder
         */
        public Builder from(String from) {
            this.from = from;
            return this;
        }

        /**
         * Sets the reply-to address for this request.
         *
         * @param replyTo reply-to address
         * @return this builder
         */
        public Builder replyTo(String replyTo) {
            this.replyTo = replyTo;
            return this;
        }

        /**
         * Adds primary recipients.
         *
         * @param recipients one or more email addresses
         * @return this builder
         */
        public Builder to(String... recipients) {
            addAll(this.to, recipients);
            return this;
        }

        /**
         * Adds primary recipients.
         *
         * @param recipients list of email addresses
         * @return this builder
         */
        public Builder to(List<String> recipients) {
            addAll(this.to, recipients);
            return this;
        }

        /**
         * Adds cc recipients.
         *
         * @param recipients one or more email addresses
         * @return this builder
         */
        public Builder cc(String... recipients) {
            addAll(this.cc, recipients);
            return this;
        }

        /**
         * Adds cc recipients.
         *
         * @param recipients list of email addresses
         * @return this builder
         */
        public Builder cc(List<String> recipients) {
            addAll(this.cc, recipients);
            return this;
        }

        /**
         * Adds bcc recipients.
         *
         * @param recipients one or more email addresses
         * @return this builder
         */
        public Builder bcc(String... recipients) {
            addAll(this.bcc, recipients);
            return this;
        }

        /**
         * Adds bcc recipients.
         *
         * @param recipients list of email addresses
         * @return this builder
         */
        public Builder bcc(List<String> recipients) {
            addAll(this.bcc, recipients);
            return this;
        }

        /**
         * Sets the subject line.
         *
         * @param subject subject text
         * @return this builder
         */
        public Builder subject(String subject) {
            this.subject = subject;
            return this;
        }

        /**
         * Sets the email body.
         *
         * @param body body instance (plain/html/alternative)
         * @return this builder
         */
        public Builder body(EmailBody body) {
            this.body = body;
            return this;
        }

        /**
         * Adds a single attachment (ignored if null).
         *
         * @param attachment attachment source
         * @return this builder
         */
        public Builder attachment(AttachmentSource attachment) {
            if (attachment != null) {
                this.attachments.add(attachment);
            }
            return this;
        }

        /**
         * Adds a list of attachments (null entries are ignored).
         *
         * @param attachments list of attachments
         * @return this builder
         */
        public Builder attachments(List<AttachmentSource> attachments) {
            if (attachments != null) {
                for (AttachmentSource source : attachments) {
                    if (source != null) {
                        this.attachments.add(source);
                    }
                }
            }
            return this;
        }

        /**
         * Adds a single header.
         *
         * @param key header name
         * @param value header value
         * @return this builder
         */
        public Builder header(String key, String value) {
            if (key != null && value != null) {
                this.headers.put(key, value);
            }
            return this;
        }

        /**
         * Adds multiple headers.
         *
         * @param headers headers map
         * @return this builder
         */
        public Builder headers(Map<String, String> headers) {
            if (headers != null) {
                this.headers.putAll(headers);
            }
            return this;
        }

        /**
         * Sets tracking options (pixel URL + params).
         *
         * @param trackingOptions tracking configuration
         * @return this builder
         */
        public Builder tracking(TrackingOptions trackingOptions) {
            this.trackingOptions = trackingOptions;
            return this;
        }

        /**
         * Requests read/return receipts via SMTP headers.
         *
         * @param requestReadReceipt true to set receipt headers
         * @return this builder
         */
        public Builder requestReadReceipt(boolean requestReadReceipt) {
            this.requestReadReceipt = requestReadReceipt;
            return this;
        }

        /**
         * Builds the immutable EmailRequest.
         *
         * @return email request
         * @throws EmailValidationException if there is no recipient or a field contains CR, LF or NUL
         */
        public EmailRequest build() {
            if (to.isEmpty() && cc.isEmpty() && bcc.isEmpty()) {
                throw new EmailValidationException("At least one recipient is required (to, cc, or bcc)");
            }
            HeaderValidation.value(from, "From");
            HeaderValidation.value(replyTo, "Reply-To");
            HeaderValidation.value(subject, "Subject");
            for (String recipient : to) HeaderValidation.value(recipient, "Recipient");
            for (String recipient : cc) HeaderValidation.value(recipient, "Recipient");
            for (String recipient : bcc) HeaderValidation.value(recipient, "Recipient");
            for (Map.Entry<String, String> header : headers.entrySet()) {
                HeaderValidation.customHeader(header.getKey(), header.getValue());
            }
            return new EmailRequest(this);
        }

        private static void addAll(List<String> target, String... values) {
            if (values == null) {
                return;
            }
            for (String value : values) {
                if (value != null && !value.trim().isEmpty()) {
                    target.add(value);
                }
            }
        }

        private static void addAll(List<String> target, List<String> values) {
            if (values == null) {
                return;
            }
            for (String value : values) {
                if (value != null && !value.trim().isEmpty()) {
                    target.add(value);
                }
            }
        }
    }
}
