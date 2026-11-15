package es.construk.sendmail.internal;

import es.construk.sendmail.TrackingOptions;
import es.construk.sendmail.smtp.SmtpConfig;
import es.construk.sendmail.smtp.TlsMode;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Map;
import java.util.Properties;

/** Shared implementation details for the two mutually exclusive SMTP adapters. */
public final class SmtpSupport {
    private SmtpSupport() { }

    /** @param config immutable configuration
     * @return independent JavaMail session properties */
    public static Properties properties(SmtpConfig config) {
        Properties props = new Properties();
        props.putAll(config.getDefaultProperties());
        props.putAll(config.getProperties());
        props.setProperty("mail.smtp.host", config.getHost());
        props.setProperty("mail.smtp.port", String.valueOf(config.getPort()));
        props.setProperty("mail.smtp.auth", String.valueOf(config.isAuth()));
        props.setProperty("mail.smtp.connectiontimeout", String.valueOf(config.getConnectionTimeoutMs()));
        props.setProperty("mail.smtp.timeout", String.valueOf(config.getReadTimeoutMs()));
        props.setProperty("mail.smtp.writetimeout", String.valueOf(config.getWriteTimeoutMs()));
        props.setProperty("mail.smtp.starttls.enable", String.valueOf(config.getTlsMode() == TlsMode.STARTTLS));
        props.setProperty("mail.smtp.starttls.required", String.valueOf(config.getTlsMode() == TlsMode.STARTTLS));
        props.setProperty("mail.smtp.ssl.enable", String.valueOf(config.getTlsMode() == TlsMode.SSL));
        if (!props.containsKey("mail.smtp.ssl.checkserveridentity")) {
            props.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        }
        props.setProperty("mail.debug", String.valueOf(config.isDebug()));
        // Do not pin TLS versions: the JVM's enabled protocols and trust store apply.
        return props;
    }

    /** @param html HTML body
     * @param tracking optional tracking configuration
     * @return HTML with an escaped tracking pixel */
    public static String applyTracking(String html, TrackingOptions tracking) {
        if (html == null || tracking == null || !tracking.isEnabled()) return html;
        String base = tracking.getPixelUrl();
        int fragmentIndex = base.indexOf('#');
        String fragment = fragmentIndex < 0 ? "" : base.substring(fragmentIndex);
        StringBuilder url = new StringBuilder(fragmentIndex < 0 ? base : base.substring(0, fragmentIndex));
        for (Map.Entry<String, String> entry : tracking.getParams().entrySet()) {
            char last = url.charAt(url.length() - 1);
            if (url.indexOf("?") < 0) url.append('?');
            else if (last != '?' && last != '&') url.append('&');
            url.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        url.append(fragment);
        String escaped = url.toString().replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;");
        String image = "<img src=\"" + escaped
                + "\" alt=\"tracking-pixel\" style=\"display:none;width:1px;height:1px;\"/>";
        int index = lastIndexOfIgnoreCase(html, "</body>");
        return index < 0 ? html + image : html.substring(0, index) + image + html.substring(index);
    }

    /** Searches the original string: lower-casing can change its length (for example U+0130). */
    private static int lastIndexOfIgnoreCase(String text, String token) {
        for (int i = text.length() - token.length(); i >= 0; i--) {
            if (text.regionMatches(true, i, token, 0, token.length())) return i;
        }
        return -1;
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
