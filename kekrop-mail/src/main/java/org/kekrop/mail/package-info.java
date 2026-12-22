/**
 * The framework's outgoing mail: the message builder ({@link org.kekrop.mail.KekropMailMessage}), the
 * queueing entry point ({@link org.kekrop.mail.KekropMail}), the outbox entity
 * ({@link org.kekrop.mail.outbox.MailOutbox}), the settings ({@link org.kekrop.mail.config.KekropMailSettings}),
 * the SMTP connector (package {@code org.kekrop.mail.smtp}) and the lifecycle module
 * ({@link org.kekrop.mail.KekropMailModule}), which runs the background sender that drains the outbox
 * through the connector. An application uses the message builder, {@code KekropMail.enqueue} and the
 * {@code mail.*} settings; the sender, the connector types and the outbox entity are the module's own and
 * public only so that the test kit can reach them.
 */
package org.kekrop.mail;
