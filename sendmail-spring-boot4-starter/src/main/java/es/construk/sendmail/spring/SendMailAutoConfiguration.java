package es.construk.sendmail.spring;

import es.construk.sendmail.CircuitBreakerPolicy;
import es.construk.sendmail.DefaultEmailClient;
import es.construk.sendmail.EmailClient;
import es.construk.sendmail.MailTransport;
import es.construk.sendmail.RetryPolicy;
import es.construk.sendmail.smtp.SmtpConfig;
import es.construk.sendmail.smtp.SmtpMailTransport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot auto-configuration for SendMail components.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({SendMailAutoConfiguration.SmtpProperties.class, SendMailAutoConfiguration.RetryProperties.class,
        SendMailAutoConfiguration.CircuitBreakerProperties.class})
@ConditionalOnClass({EmailClient.class, SmtpMailTransport.class})
@ConditionalOnMissingBean(EmailClient.class)
public class SendMailAutoConfiguration {
    /**
     * Builds SmtpConfig either from a custom provider or from properties.
     *
     * @param provider optional provider bean
     * @param properties bound properties
     * @return SMTP configuration
     */
    @Bean
    @ConditionalOnMissingBean({SmtpConfig.class, MailTransport.class})
    public SmtpConfig smtpConfig(ObjectProvider<SmtpConfigProvider> provider, SmtpProperties properties) {
        SmtpConfigProvider configProvider = provider.getIfAvailable();
        if (configProvider != null) {
            SmtpConfig config = configProvider.load();
            if (config == null) {
                throw new IllegalStateException("SmtpConfigProvider returned null");
            }
            return config;
        }
        return buildFromProperties(properties);
    }

    /**
     * Creates a MailTransport based on SmtpConfig.
     *
     * @param config SMTP configuration
     * @return mail transport
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(SmtpMailTransport.class)
    public MailTransport mailTransport(SmtpConfig config) {
        return new SmtpMailTransport(config);
    }

    /**
     * Creates the default EmailClient bean.
     *
     * @param transport mail transport
     * @param retryPolicy optional user-defined retry policy, which takes precedence over properties
     * @param retry bound retry properties
     * @param circuitBreakerPolicy optional user-defined circuit breaker, which takes precedence over properties
     * @param circuitBreaker bound circuit-breaker properties
     * @return email client
     */
    @Bean
    @ConditionalOnMissingBean
    public EmailClient emailClient(MailTransport transport, ObjectProvider<RetryPolicy> retryPolicy, RetryProperties retry,
                                   ObjectProvider<CircuitBreakerPolicy> circuitBreakerPolicy,
                                   CircuitBreakerProperties circuitBreaker) {
        RetryPolicy policy = retryPolicy.getIfAvailable();
        CircuitBreakerPolicy breaker = circuitBreakerPolicy.getIfAvailable();
        return DefaultEmailClient.builder(transport)
                .retryPolicy(policy != null ? policy : buildRetryPolicy(retry))
                .circuitBreaker(breaker != null ? breaker : buildCircuitBreakerPolicy(circuitBreaker))
                .build();
    }

    private CircuitBreakerPolicy buildCircuitBreakerPolicy(CircuitBreakerProperties properties) {
        CircuitBreakerPolicy.Builder builder = CircuitBreakerPolicy.builder();
        if (properties.getEnabled() != null) {
            builder.enabled(properties.getEnabled());
        }
        if (properties.getFailureThreshold() != null) {
            builder.failureThreshold(properties.getFailureThreshold());
        }
        if (properties.getOpenDurationMs() != null) {
            builder.openDurationMs(properties.getOpenDurationMs());
        }
        return builder.build();
    }

    private RetryPolicy buildRetryPolicy(RetryProperties properties) {
        RetryPolicy.Builder builder = RetryPolicy.builder();
        if (properties.getMaxAttempts() != null) {
            builder.maxAttempts(properties.getMaxAttempts());
        }
        if (properties.getInitialBackoffMs() != null) {
            builder.initialBackoffMs(properties.getInitialBackoffMs());
        }
        if (properties.getMaxBackoffMs() != null) {
            builder.maxBackoffMs(properties.getMaxBackoffMs());
        }
        if (properties.getMultiplier() != null) {
            builder.multiplier(properties.getMultiplier());
        }
        if (properties.getJitter() != null) {
            builder.jitter(properties.getJitter());
        }
        return builder.build();
    }

    private SmtpConfig buildFromProperties(SmtpProperties properties) {
        SmtpConfig.Builder builder = SmtpConfig.builder();
        if (properties.getHost() != null) {
            builder.host(properties.getHost());
        }
        if (properties.getPort() != null) {
            builder.port(properties.getPort());
        }
        if (properties.getUsername() != null) {
            builder.username(properties.getUsername());
        }
        if (properties.getPassword() != null) {
            builder.password(properties.getPassword());
        }
        if (properties.getAuth() != null) {
            builder.auth(properties.getAuth());
        }
        if (properties.getAllowInsecureAuthentication() != null) {
            builder.allowInsecureAuthentication(properties.getAllowInsecureAuthentication());
        }
        if (properties.getTlsMode() != null) {
            builder.tlsMode(properties.getTlsMode());
        }
        if (properties.getConnectionTimeoutMs() != null) {
            builder.connectionTimeoutMs(properties.getConnectionTimeoutMs());
        }
        if (properties.getReadTimeoutMs() != null) {
            builder.readTimeoutMs(properties.getReadTimeoutMs());
        }
        if (properties.getWriteTimeoutMs() != null) {
            builder.writeTimeoutMs(properties.getWriteTimeoutMs());
        }
        if (properties.getMaxMessagesPerConnection() != null) {
            builder.maxMessagesPerConnection(properties.getMaxMessagesPerConnection());
        }
        if (properties.getDebug() != null) {
            builder.debug(properties.getDebug());
        }
        if (properties.getDefaultFrom() != null) {
            builder.defaultFrom(properties.getDefaultFrom());
        }
        if (properties.getDefaultReplyTo() != null) {
            builder.defaultReplyTo(properties.getDefaultReplyTo());
        }
        if (properties.getProperties() != null) {
            builder.properties(properties.getProperties());
        }
        return builder.build();
    }

    /**
     * Properties holder bound from sendmail.smtp.*.
     */
    @ConfigurationProperties(prefix = "sendmail.smtp")
    public static class SmtpProperties extends SendMailSmtpProperties {
    }

    /**
     * Properties holder bound from sendmail.retry.*.
     */
    @ConfigurationProperties(prefix = "sendmail.retry")
    public static class RetryProperties extends SendMailRetryProperties {
    }

    /**
     * Properties holder bound from sendmail.circuit-breaker.*.
     */
    @ConfigurationProperties(prefix = "sendmail.circuit-breaker")
    public static class CircuitBreakerProperties extends SendMailCircuitBreakerProperties {
    }
}
