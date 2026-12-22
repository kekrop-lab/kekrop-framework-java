package org.kekrop.mail.outbox;

/**
 * The closed set of states an outbox row is in (MAIL-OUTBOX-2). {@link #PENDING} waits for a sender,
 * {@link #SENDING} is claimed by one under a lease, the other three are terminal.
 */
public enum MailStatus {

    /** Waiting, with a next-attempt time. A new row is written in this state. */
    PENDING,

    /** Claimed by a sender, with a lease expiry. */
    SENDING,

    /** Delivered to the relay. Terminal. */
    SENT,

    /** Refused for good, or out of attempts. Terminal. */
    FAILED,

    /** Past its {@code expiresAt} before it was sent. Terminal. */
    EXPIRED
}
