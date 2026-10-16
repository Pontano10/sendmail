package es.construk.sendmail.spring;

import es.construk.sendmail.smtp.TlsMode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Spring Boot properties for the sendmail.smtp prefix.
 */
public class SendMailSmtpProperties {
    private String host;
    private Integer port;
    private String username;
    private String password;
    private Boolean auth;
    private Boolean allowInsecureAuthentication;
    private TlsMode tlsMode;
    private Integer connectionTimeoutMs;
    private Integer readTimeoutMs;
    private Integer writeTimeoutMs;
    private Integer maxMessagesPerConnection;
    private Boolean debug;
    private String defaultFrom;
    private String defaultReplyTo;
    private Map<String, String> properties = new LinkedHashMap<String, String>();

    /**
     * @return SMTP host
     */
    public String getHost() {
        return host;
    }

    /**
     * @param host SMTP host
     */
    public void setHost(String host) {
        this.host = host;
    }

    /**
     * @return SMTP port
     */
    public Integer getPort() {
        return port;
    }

    /**
     * @param port SMTP port
     */
    public void setPort(Integer port) {
        this.port = port;
    }

    /**
     * @return SMTP username
     */
    public String getUsername() {
        return username;
    }

    /**
     * @param username SMTP username
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * @return SMTP password
     */
    public String getPassword() {
        return password;
    }

    /**
     * @param password SMTP password
     */
    public void setPassword(String password) {
        this.password = password;
    }

    /**
     * @return true to use SMTP authentication
     */
    public Boolean getAuth() {
        return auth;
    }

    /**
     * @param auth true to enable SMTP authentication
     */
    public void setAuth(Boolean auth) {
        this.auth = auth;
    }

    /** @return whether plaintext AUTH is explicitly permitted */
    public Boolean getAllowInsecureAuthentication() {
        return allowInsecureAuthentication;
    }

    /** @param allowInsecureAuthentication sandbox-only plaintext AUTH opt-in */
    public void setAllowInsecureAuthentication(Boolean allowInsecureAuthentication) {
        this.allowInsecureAuthentication = allowInsecureAuthentication;
    }

    /**
     * @return TLS mode
     */
    public TlsMode getTlsMode() {
        return tlsMode;
    }

    /**
     * @param tlsMode TLS mode
     */
    public void setTlsMode(TlsMode tlsMode) {
        this.tlsMode = tlsMode;
    }

    /**
     * @return connection timeout in milliseconds
     */
    public Integer getConnectionTimeoutMs() {
        return connectionTimeoutMs;
    }

    /**
     * @param connectionTimeoutMs connection timeout in milliseconds
     */
    public void setConnectionTimeoutMs(Integer connectionTimeoutMs) {
        this.connectionTimeoutMs = connectionTimeoutMs;
    }

    /**
     * @return read timeout in milliseconds
     */
    public Integer getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /**
     * @param readTimeoutMs read timeout in milliseconds
     */
    public void setReadTimeoutMs(Integer readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * @return write timeout in milliseconds
     */
    public Integer getWriteTimeoutMs() {
        return writeTimeoutMs;
    }

    /**
     * @param writeTimeoutMs write timeout in milliseconds
     */
    public void setWriteTimeoutMs(Integer writeTimeoutMs) {
        this.writeTimeoutMs = writeTimeoutMs;
    }

    /** @return messages a reused connection carries before reconnecting */
    public Integer getMaxMessagesPerConnection() {
        return maxMessagesPerConnection;
    }

    /** @param maxMessagesPerConnection messages per reused connection */
    public void setMaxMessagesPerConnection(Integer maxMessagesPerConnection) {
        this.maxMessagesPerConnection = maxMessagesPerConnection;
    }

    /**
     * @return true to enable JavaMail debug logs
     */
    public Boolean getDebug() {
        return debug;
    }

    /**
     * @param debug true to enable JavaMail debug logs
     */
    public void setDebug(Boolean debug) {
        this.debug = debug;
    }

    /**
     * @return default from address
     */
    public String getDefaultFrom() {
        return defaultFrom;
    }

    /**
     * @param defaultFrom default from address
     */
    public void setDefaultFrom(String defaultFrom) {
        this.defaultFrom = defaultFrom;
    }

    /**
     * @return default reply-to address
     */
    public String getDefaultReplyTo() {
        return defaultReplyTo;
    }

    /**
     * @param defaultReplyTo default reply-to address
     */
    public void setDefaultReplyTo(String defaultReplyTo) {
        this.defaultReplyTo = defaultReplyTo;
    }

    /**
     * @return extra SMTP properties
     */
    public Map<String, String> getProperties() {
        return properties;
    }

    /**
     * @param properties extra SMTP properties
     */
    public void setProperties(Map<String, String> properties) {
        this.properties = properties == null ? new LinkedHashMap<String, String>() : properties;
    }
}
