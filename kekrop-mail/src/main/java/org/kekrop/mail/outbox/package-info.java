/**
 * The outbox table: one {@link org.kekrop.mail.outbox.MailOutbox} row per queued message and its
 * {@link org.kekrop.mail.outbox.MailStatus}. The format of the extra-headers column is a recorded contract
 * (MAIL-OUTBOX-8); its codec is internal to {@code org.kekrop.mail}.
 */
package org.kekrop.mail.outbox;
