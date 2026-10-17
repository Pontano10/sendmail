package es.construk.sendmail.spring;

import es.construk.sendmail.*;
import es.construk.sendmail.smtp.*;
import org.junit.Test;
import static org.junit.Assert.*;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.util.*;

public class AutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SendMailAutoConfiguration.class));

    @Test public void bindsAllSmtpSettingsAndCreatesClientAndTransport() {
        runner.withPropertyValues("sendmail.smtp.host=smtp.example.test", "sendmail.smtp.port=587",
                "sendmail.smtp.username=user", "sendmail.smtp.password=secret", "sendmail.smtp.auth=true",
                "sendmail.smtp.tls-mode=STARTTLS", "sendmail.smtp.default-from=from@example.test",
                "sendmail.smtp.default-reply-to=reply@example.test", "sendmail.smtp.connection-timeout-ms=100",
                "sendmail.smtp.read-timeout-ms=200", "sendmail.smtp.write-timeout-ms=300",
                "sendmail.smtp.debug=true", "sendmail.smtp.allow-insecure-authentication=false",
                "sendmail.smtp.max-messages-per-connection=7",
                "sendmail.smtp.properties[mail.smtp.localhost]=client.example.test")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    SmtpConfig config = context.getBean(SmtpConfig.class);
                    assertEquals("smtp.example.test", config.getHost()); assertEquals(587, config.getPort());
                    assertTrue(config.isAuth()); assertTrue(config.isDebug());
                    assertFalse(config.isAllowInsecureAuthentication());
                    assertEquals("user", config.getUsername()); assertEquals("secret", config.getPassword());
                    assertEquals(TlsMode.STARTTLS, config.getTlsMode()); assertEquals(100, config.getConnectionTimeoutMs());
                    assertEquals(200, config.getReadTimeoutMs()); assertEquals(300, config.getWriteTimeoutMs());
                    assertEquals("from@example.test", config.getDefaultFrom()); assertEquals("reply@example.test", config.getDefaultReplyTo());
                    assertEquals("client.example.test", config.getProperties().get("mail.smtp.localhost"));
                    assertEquals(7, config.getMaxMessagesPerConnection());
                    assertTrue(context.getBean(EmailClient.class) instanceof DefaultEmailClient);
                    assertTrue(context.getBean(MailTransport.class) instanceof SmtpMailTransport);
                });
    }

    @Test public void providerAndUserBeansTakePrecedence() {
        SmtpConfig config = SmtpConfig.builder().host("provided").auth(false).build();
        runner.withBean(SmtpConfigProvider.class, () -> () -> config).run(context -> {
            assertNull(context.getStartupFailure()); assertSame(config, context.getBean(SmtpConfig.class));
        });
        runner.withBean(SmtpConfig.class, () -> config).run(context -> {
            assertNull(context.getStartupFailure()); assertSame(config, context.getBean(SmtpConfig.class));
        });
        MailTransport custom = request -> EmailResult.success("custom", "OK");
        runner.withBean(MailTransport.class, () -> custom).run(context -> {
            assertNull(context.getStartupFailure()); assertSame(custom, context.getBean(MailTransport.class));
            assertEquals(0, context.getBeansOfType(SmtpConfig.class).size());
        });
        EmailClient client = new DefaultEmailClient(custom);
        runner.withBean(EmailClient.class, () -> client).run(context -> {
            assertNull(context.getStartupFailure()); assertSame(client, context.getBean(EmailClient.class));
            assertEquals(0, context.getBeansOfType(MailTransport.class).size());
        });
        client.close();
    }

    @Test public void providerNullAndInvalidPropertiesFailAtStartup() {
        runner.withBean(SmtpConfigProvider.class, () -> () -> null).run(context -> assertNotNull(context.getStartupFailure()));
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false", "sendmail.smtp.port=0")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test public void optionalPropertiesUseCoreDefaultsAndPropertyMapsCanReset() {
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false").run(context -> {
            assertNull(context.getStartupFailure()); SmtpConfig config = context.getBean(SmtpConfig.class);
            assertEquals(25, config.getPort()); assertFalse(config.isAuth()); assertEquals(TlsMode.STARTTLS, config.getTlsMode());
        });
        SendMailSmtpProperties properties = new SendMailSmtpProperties();
        properties.setProperties(Collections.singletonMap("key", "value")); assertEquals("value", properties.getProperties().get("key"));
        properties.setProperties(null); assertTrue(properties.getProperties().isEmpty());
    }

    @Test public void plaintextAuthenticationRequiresAnExplicitSandboxOptIn() {
        ApplicationContextRunner configured = runner.withPropertyValues("sendmail.smtp.host=localhost",
                "sendmail.smtp.username=test-user", "sendmail.smtp.password=test-password", "sendmail.smtp.tls-mode=NONE");
        configured.run(context -> assertNotNull(context.getStartupFailure()));
        configured.withPropertyValues("sendmail.smtp.allow-insecure-authentication=true").run(context -> {
            assertNull(context.getStartupFailure());
            assertTrue(context.getBean(SmtpConfig.class).isAllowInsecureAuthentication());
        });
    }

    @Test public void retryIsOnByDefaultAndConfigurable() {
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false").run(context -> {
            assertNull(context.getStartupFailure());
            DefaultEmailClient client = (DefaultEmailClient) context.getBean(EmailClient.class);
            assertEquals(3, client.getRetryPolicy().getMaxAttempts());
            assertEquals(1000, client.getRetryPolicy().backoffMs(1));
        });
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false", "sendmail.retry.max-attempts=1")
                .run(context -> assertEquals(1,
                        ((DefaultEmailClient) context.getBean(EmailClient.class)).getRetryPolicy().getMaxAttempts()));
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false",
                "sendmail.retry.max-attempts=4", "sendmail.retry.initial-backoff-ms=50",
                "sendmail.retry.max-backoff-ms=120", "sendmail.retry.multiplier=3").run(context -> {
            assertNull(context.getStartupFailure());
            RetryPolicy policy = ((DefaultEmailClient) context.getBean(EmailClient.class)).getRetryPolicy();
            assertEquals(4, policy.getMaxAttempts());
            assertEquals(50, policy.backoffMs(1));
            assertEquals(120, policy.backoffMs(2));
        });
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false", "sendmail.retry.max-attempts=0")
                .run(context -> assertNotNull(context.getStartupFailure()));
        RetryPolicy custom = RetryPolicy.builder().maxAttempts(2).build();
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false", "sendmail.retry.max-attempts=5")
                .withBean(RetryPolicy.class, () -> custom).run(context -> {
            assertNull(context.getStartupFailure());
            assertSame(custom, ((DefaultEmailClient) context.getBean(EmailClient.class)).getRetryPolicy());
        });
    }

    @Test public void circuitBreakerAndJitterAreConfigurable() {
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false").run(context -> {
            DefaultEmailClient client = (DefaultEmailClient) context.getBean(EmailClient.class);
            assertEquals(CircuitBreakerPolicy.defaults().getFailureThreshold(),
                    client.getCircuitBreakerPolicy().getFailureThreshold());
            assertTrue(client.getCircuitBreakerPolicy().isEnabled());
            assertEquals(0.2, client.getRetryPolicy().getJitter(), 0.0);
        });
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false",
                "sendmail.circuit-breaker.failure-threshold=3", "sendmail.circuit-breaker.open-duration-ms=1500",
                "sendmail.retry.jitter=0").run(context -> {
            assertNull(context.getStartupFailure());
            DefaultEmailClient client = (DefaultEmailClient) context.getBean(EmailClient.class);
            assertEquals(3, client.getCircuitBreakerPolicy().getFailureThreshold());
            assertEquals(1500, client.getCircuitBreakerPolicy().getOpenDurationMs());
            assertEquals(0.0, client.getRetryPolicy().getJitter(), 0.0);
        });
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false",
                "sendmail.circuit-breaker.enabled=false").run(context ->
                assertFalse(((DefaultEmailClient) context.getBean(EmailClient.class))
                        .getCircuitBreakerPolicy().isEnabled()));
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false",
                "sendmail.circuit-breaker.failure-threshold=0").run(context -> assertNotNull(context.getStartupFailure()));
        CircuitBreakerPolicy custom = CircuitBreakerPolicy.builder().failureThreshold(9).build();
        runner.withPropertyValues("sendmail.smtp.host=host", "sendmail.smtp.auth=false",
                "sendmail.circuit-breaker.failure-threshold=3")
                .withBean(CircuitBreakerPolicy.class, () -> custom).run(context -> assertSame(custom,
                        ((DefaultEmailClient) context.getBean(EmailClient.class)).getCircuitBreakerPolicy()));
    }
}
