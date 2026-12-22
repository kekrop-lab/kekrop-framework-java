package org.kekrop.mail.smtp;

/**
 * The outcome of one message of a batch (MAIL-CONNECTOR-5). A failure at connection, TLS, authentication or
 * {@code MAIL FROM} is not the outcome of a message: it is the server failure of the whole batch
 * ({@link SmtpBatchResult#serverFailure()}).
 */
public enum OutcomeKind {

    /** The server accepted the message. */
    SENT,

    /** The server refused the message at {@code RCPT TO} or {@code DATA} with a 4xx reply; retry it. */
    TEMPORARY,

    /**
     * The server refused the message at {@code RCPT TO} or {@code DATA} with a 5xx reply, or the message
     * could not be assembled locally (MAIL-CONNECTOR-5); the sender does not retry it.
     */
    PERMANENT
}
