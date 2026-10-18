package es.construk.sendmail.internal;

/**
 * Marks a failure that happened before the server was contacted, such as an
 * unreadable attachment. The circuit breaker does not count it against the server.
 */
public interface LocalFailure {
}
