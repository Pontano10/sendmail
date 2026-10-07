package es.construk.sendmail.internal;

import es.construk.sendmail.EmailValidationException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Validation shared by builders and SMTP implementations. */
public final class HeaderValidation {
    private static final Pattern NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final Set<String> RESERVED = new HashSet<>(Arrays.asList(
            "from", "to", "cc", "bcc", "subject", "reply-to", "sender", "return-path",
            "content-type", "content-transfer-encoding", "mime-version", "message-id", "date"));
    private HeaderValidation() { }

    /** @param value metadata value
     * @param field field name used in diagnostics */
    public static void value(String value, String field) {
        if (value != null && (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.indexOf(0) >= 0)) {
            throw new EmailValidationException(field + " cannot contain CR, LF or NUL");
        }
    }

    /** @param name custom header name
     * @param value custom header value */
    public static void customHeader(String name, String value) {
        if (name == null || !NAME.matcher(name).matches()) throw new EmailValidationException("Invalid header name");
        if (value == null) throw new EmailValidationException("Header value is required");
        if (RESERVED.contains(name.toLowerCase(Locale.ROOT))) {
            throw new EmailValidationException("Use the dedicated request field for reserved headers");
        }
        value(value, "Header value");
    }
}
