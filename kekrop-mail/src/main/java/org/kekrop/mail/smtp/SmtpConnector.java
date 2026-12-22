package org.kekrop.mail.smtp;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.URLName;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Consumer;
import javax.net.ssl.SSLSocketFactory;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPTransport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.logger.KekropLogger;
import org.kekrop.logger.LogLevel;
import org.kekrop.mail.KekropMailMessage;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;

/**
 * The SMTP connector: sends one batch of messages over one connection and classifies every failure by the
 * stage of the SMTP conversation it came at (MAIL-CONNECTOR-1 to MAIL-CONNECTOR-12). The SMTP client is
 * Angus Mail; the connector keeps no connection and no state between batches, so one instance may be used
 * from several threads. Internal to the module, public only for the test kit and the module's own tests.
 *
 * <p>Classification, provider-neutral (MAIL-CONNECTOR-8): a failure at connection, TLS, authentication or
 * {@code MAIL FROM}, any connection that breaks or times out with no reply to classify, and a reply at
 * {@code RCPT TO} or {@code DATA} that is neither 4xx nor 5xx, end the batch as a server or configuration
 * failure. A 4xx or 5xx reply at {@code RCPT TO} or {@code DATA} is a temporary or permanent failure of that
 * one message and the batch goes on. A message that cannot be assembled locally (which a built
 * {@link KekropMailMessage} and validated settings make practically unreachable) is a permanent failure of
 * that message alone, MAIL-CONNECTOR-5: its outcome text is the exception's class name, never the exception's
 * text, which may quote the recipient.
 *
 * <p>Logging goes through {@link KekropLogger}. A reply at {@code RCPT TO} or {@code DATA} is logged by stage
 * and reply code only, since it may quote the recipient; the full text stays in the outcome or the returned
 * failure. No log line carries a body, the password, a recipient address or a subject (MAIL-CONNECTOR-12).
 */
public final class SmtpConnector implements BatchConnector {

    /**
     * The domain of every {@code Message-ID} (MAIL-CONNECTOR-13): fixed, so the identifier depends on the
     * row id alone. The {@code .invalid} top-level domain (RFC 2606) can never collide with a real host.
     */
    static final @NotNull String MESSAGE_ID_DOMAIN = "kekrop-mail.invalid";

    private static final @NotNull KekropLogger LOG = KekropLogger.getLogger(SmtpConnector.class);

    private static final @NotNull String CHARSET = StandardCharsets.UTF_8.name();

    private final @NotNull KekropMailSettings settings;
    private final @Nullable SSLSocketFactory socketFactory;
    private final @Nullable Consumer<String> logTap;
    private final @NotNull Assembler assembler;

    /**
     * Creates a connector for the given settings; TLS trust is the JVM's default.
     *
     * @param settings the started module's settings, never {@code null}
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public SmtpConnector(@NotNull KekropMailSettings settings) {
        this(settings, null, null, null);
    }

    /**
     * Creates a connector for the tests: with its own TLS socket factory, since the test server has a
     * self-signed certificate (the server identity is checked either way), with a tap that receives every
     * log line, since the log backend may be a no-op one, and with its own assembler, since a built message
     * and validated settings never make the real one fail.
     */
    SmtpConnector(
            @NotNull KekropMailSettings settings,
            @Nullable SSLSocketFactory socketFactory,
            @Nullable Consumer<String> logTap,
            @Nullable Assembler assembler) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.socketFactory = socketFactory;
        this.logTap = logTap;
        this.assembler = assembler != null ? assembler : this::assemble;
    }

    /**
     * Sends the batch over one new connection and closes it (MAIL-CONNECTOR-1). An empty batch opens no
     * connection. A failure of the SMTP conversation is not thrown: it is classified into a per-message outcome
     * or into the result's server failure (MAIL-CONNECTOR-5 to MAIL-CONNECTOR-7).
     *
     * @param batch the messages, in the order to send them, never {@code null}
     * @return the outcomes and the server failure, if any, never {@code null}
     * @throws NullPointerException if {@code batch} is {@code null}
     */
    @Override
    public @NotNull SmtpBatchResult send(@NotNull List<OutgoingMail> batch) {
        Objects.requireNonNull(batch, "batch");
        if (batch.isEmpty()) {
            return new SmtpBatchResult(List.of(), null);
        }
        Session session = Session.getInstance(sessionProperties());
        SMTPTransport transport =
                new SMTPTransport(session, new URLName("smtp", null, -1, null, null, null));
        List<MailOutcome> outcomes = new ArrayList<>(batch.size());
        Halt halt;
        try {
            halt = connect(transport);
            if (halt == null) {
                halt = sendAll(session, transport, batch, outcomes);
            }
        } finally {
            closeQuietly(transport);
        }
        logResult(batch.size(), outcomes, halt);
        return new SmtpBatchResult(outcomes, halt == null ? null : halt.text());
    }

    private @NotNull Properties sessionProperties() {
        Properties props = new Properties();
        // Every network wait is bounded (MAIL-CONNECTOR-3); Angus counts in milliseconds.
        String millis = String.valueOf(settings.smtpTimeoutSeconds() * 1000L);
        props.put("mail.smtp.connectiontimeout", millis);
        props.put("mail.smtp.timeout", millis);
        props.put("mail.smtp.writetimeout", millis);
        switch (settings.smtpSecurity()) {
            case NONE -> {
                // Plain connection.
            }
            case STARTTLS -> {
                props.put("mail.smtp.starttls.enable", "true");
                // Required: a server that does not offer the upgrade fails, never a plain-text
                // fall-back.
                props.put("mail.smtp.starttls.required", "true");
            }
            case TLS -> props.put("mail.smtp.ssl.enable", "true");
        }
        if (settings.smtpSecurity() != SmtpSecurity.NONE) {
            // Angus does not verify the certificate's host name unless told to.
            props.put("mail.smtp.ssl.checkserveridentity", "true");
            if (socketFactory != null) {
                props.put("mail.smtp.ssl.socketFactory", socketFactory);
            }
        }
        if (!settings.smtpUsername().isEmpty()) {
            props.put("mail.smtp.auth", "true");
        }
        return props;
    }

    /**
     * Connects, upgrades and authenticates (MAIL-CONNECTOR-2, MAIL-CONNECTOR-4); every failure here is a
     * server or configuration failure (MAIL-CONNECTOR-6).
     *
     * @return the failure, or {@code null} when the connection is ready
     */
    private @Nullable Halt connect(@NotNull SMTPTransport transport) {
        String username = settings.smtpUsername();
        try {
            if (username.isEmpty()) {
                transport.connect(settings.smtpHost(), settings.smtpPort(), null, null);
            } else {
                transport.connect(
                        settings.smtpHost(),
                        settings.smtpPort(),
                        username,
                        settings.smtpPassword());
            }
            return null;
        } catch (MessagingException e) {
            String text = failureText(transport, e);
            return new Halt(text, text);
        }
    }

    /**
     * Sends the messages one by one.
     *
     * @return the server failure that ended the batch, or {@code null}
     */
    private @Nullable Halt sendAll(
            @NotNull Session session,
            @NotNull SMTPTransport transport,
            @NotNull List<OutgoingMail> batch,
            @NotNull List<MailOutcome> outcomes) {
        for (OutgoingMail mail : batch) {
            MimeMessage mime;
            try {
                mime = assembler.assemble(session, mail);
            } catch (MessagingException | UnsupportedEncodingException e) {
                // A local failure, no server refused anything: the message can never be sent as
                // built, so it
                // is a permanent failure of this message alone and the batch goes on
                // (MAIL-CONNECTOR-5). The
                // text names the exception class only: the exception's own text may quote the
                // recipient.
                outcomes.add(
                        new MailOutcome(
                                mail.rowId(), OutcomeKind.PERMANENT, e.getClass().getName()));
                log(
                        LogLevel.FINE,
                        "Message of row "
                                + mail.rowId()
                                + " could not be assembled: "
                                + e.getClass().getSimpleName());
                continue;
            }
            try {
                transport.sendMessage(mime, mime.getAllRecipients());
                outcomes.add(new MailOutcome(mail.rowId(), OutcomeKind.SENT, null));
            } catch (SendFailedException e) {
                MailOutcome outcome = classifyMessageFailure(transport, mail.rowId(), e);
                if (outcome == null) {
                    // MAIL FROM refused, or a reply at RCPT TO / DATA that is neither 4xx nor 5xx:
                    // the sender,
                    // the relay or the protocol is at fault, not the message (MAIL-CONNECTOR-6).
                    return halt(transport, mail.rowId(), e);
                }
                outcomes.add(outcome);
            } catch (MessagingException e) {
                // No SMTP reply to classify: the connection broke or timed out (MAIL-CONNECTOR-6).
                String text = failureText(transport, e);
                return new Halt(text, text);
            }
        }
        return null;
    }

    /**
     * The stage and reply code of a refused command. Angus reports the stage in the refused command:
     * {@code MAIL FROM}, {@code DATA} and the dot that ends the data arrive as an
     * {@link SMTPSendFailedException}; a refused {@code RCPT TO} arrives as a plain
     * {@link SendFailedException} whose next exception is the {@link SMTPAddressFailedException} of the
     * refused address.
     *
     * @return the refusal, or {@code null} when the exception carries no SMTP command
     */
    private static @Nullable Refusal refusalOf(@NotNull SendFailedException e) {
        String command;
        int code;
        if (e instanceof SMTPSendFailedException refused) {
            command = refused.getCommand();
            code = refused.getReturnCode();
        } else if (e instanceof SMTPAddressFailedException address) {
            // Angus gives up on a reply it cannot place at all (neither 2xx, 4xx nor 5xx) at RCPT
            // TO with
            // this exception on its own, nothing wrapped around it.
            command = address.getCommand();
            code = address.getReturnCode();
        } else if (e.getNextException() instanceof SMTPAddressFailedException address) {
            command = address.getCommand();
            code = address.getReturnCode();
        } else {
            return null;
        }
        if (command == null) {
            return null;
        }
        String upper = command.trim().toUpperCase(Locale.ROOT);
        if (upper.startsWith("RCPT")) {
            return new Refusal("RCPT TO", code);
        }
        if (upper.startsWith("DATA") || upper.equals(".")) {
            return new Refusal("DATA", code);
        }
        return new Refusal(upper.startsWith("MAIL") ? "MAIL FROM" : "other", code);
    }

    /**
     * Classifies a refusal by its stage and reply class (MAIL-CONNECTOR-5).
     *
     * @return the message outcome, or {@code null} when the refusal is not a message failure: the stage is
     *         not {@code RCPT TO} or {@code DATA}, or the reply is neither 4xx nor 5xx
     */
    private @Nullable MailOutcome classifyMessageFailure(
            @NotNull SMTPTransport transport, long rowId, @NotNull SendFailedException e) {
        Refusal refusal = refusalOf(e);
        if (refusal == null || !refusal.atMessageStage()) {
            return null;
        }
        OutcomeKind kind;
        if (refusal.code() >= 400 && refusal.code() <= 499) {
            kind = OutcomeKind.TEMPORARY;
        } else if (refusal.code() >= 500 && refusal.code() <= 599) {
            kind = OutcomeKind.PERMANENT;
        } else {
            return null;
        }
        // The reply text goes to the outbox only; the log gets the row id, the stage and the code
        // (MAIL-CONNECTOR-12).
        log(
                LogLevel.FINE,
                "Message of row "
                        + rowId
                        + " refused at "
                        + refusal.stage()
                        + " with reply code "
                        + refusal.code());
        return new MailOutcome(rowId, kind, failureText(transport, e));
    }

    /**
     * Ends the batch on a refused command. A reply at {@code RCPT TO} or {@code DATA} may quote the
     * recipient, so the log line carries its stage and code only; the returned text keeps the full reply
     * (MAIL-CONNECTOR-12).
     */
    private static @NotNull Halt halt(
            @NotNull SMTPTransport transport, long rowId, @NotNull SendFailedException e) {
        String text = failureText(transport, e);
        Refusal refusal = refusalOf(e);
        if (refusal != null && refusal.atMessageStage()) {
            return new Halt(
                    text,
                    "reply code " + refusal.code() + " at " + refusal.stage() + " of row " + rowId);
        }
        return new Halt(text, text);
    }

    /**
     * The text the outbox stores as the last error and the batch result carries: the server's last reply
     * for a refusal of a command (a send failure), otherwise the exception's own message, because after a
     * broken connection the last reply is stale.
     */
    private static @NotNull String failureText(
            @NotNull SMTPTransport transport, @NotNull MessagingException e) {
        if (e instanceof SendFailedException) {
            String reply = transport.getLastServerResponse();
            if (reply != null && !reply.isBlank()) {
                return reply.strip();
            }
        }
        String message = e.getMessage();
        return message == null || message.isBlank()
                ? e.getClass().getSimpleName()
                : message.strip();
    }

    /**
     * Builds the wire message (MAIL-CONNECTOR-9 to MAIL-CONNECTOR-11, MAIL-CONNECTOR-14).
     */
    private @NotNull MimeMessage assemble(@NotNull Session session, @NotNull OutgoingMail mail)
            throws MessagingException, UnsupportedEncodingException {
        KekropMailMessage message = mail.message();
        RowMimeMessage mime = new RowMimeMessage(session, mail.rowId());
        String fromName = settings.fromName();
        mime.setFrom(
                fromName.isEmpty()
                        ? new InternetAddress(settings.from())
                        : new InternetAddress(settings.from(), fromName, CHARSET));
        mime.setRecipient(Message.RecipientType.TO, new InternetAddress(message.recipient()));
        mime.setSubject(message.subject(), CHARSET);
        for (Map.Entry<String, String> header : message.headers().entrySet()) {
            mime.addHeader(header.getKey(), header.getValue());
        }
        String text = message.text();
        String html = message.html();
        if (text != null && html != null) {
            // The plain text first, the HTML last: the last alternative is the preferred one (RFC
            // 2046).
            MimeBodyPart textPart = new MimeBodyPart();
            textPart.setText(text, CHARSET);
            MimeBodyPart htmlPart = new MimeBodyPart();
            htmlPart.setText(html, CHARSET, "html");
            MimeMultipart alternative = new MimeMultipart("alternative");
            alternative.addBodyPart(textPart);
            alternative.addBodyPart(htmlPart);
            mime.setContent(alternative);
        } else if (text != null) {
            mime.setText(text, CHARSET);
        } else {
            // build() guarantees at least one body; the null check keeps the contract visible here.
            mime.setText(
                    Objects.requireNonNull(html, "A built message has a text or an HTML body."),
                    CHARSET,
                    "html");
        }
        // Angus does this inside Transport.send; sendMessage on a connected transport does not.
        mime.saveChanges();
        return mime;
    }

    private void closeQuietly(@NotNull SMTPTransport transport) {
        try {
            transport.close();
        } catch (MessagingException e) {
            // The batch outcome is already decided; a failing QUIT changes nothing. The exception
            // text is
            // not logged: it may quote a reply.
            log(
                    LogLevel.FINE,
                    "Closing the SMTP connection failed: " + e.getClass().getSimpleName());
        }
    }

    private void logResult(int size, @NotNull List<MailOutcome> outcomes, @Nullable Halt halt) {
        long sent = outcomes.stream().filter(o -> o.kind() == OutcomeKind.SENT).count();
        long temporary = outcomes.stream().filter(o -> o.kind() == OutcomeKind.TEMPORARY).count();
        long permanent = outcomes.stream().filter(o -> o.kind() == OutcomeKind.PERMANENT).count();
        String counts =
                "batch of "
                        + size
                        + ": sent "
                        + sent
                        + ", temporary "
                        + temporary
                        + ", permanent "
                        + permanent;
        if (halt == null) {
            log(LogLevel.INFO, "SMTP " + counts);
        } else {
            log(
                    LogLevel.WARNING,
                    "SMTP "
                            + counts
                            + ", ended by a server or configuration failure: "
                            + halt.logText());
        }
    }

    private void log(@NotNull LogLevel level, @NotNull String line) {
        LOG.log(level, line);
        if (logTap != null) {
            logTap.accept(line);
        }
    }

    /** Builds the wire message of a row; a seam for the tests. */
    @FunctionalInterface
    interface Assembler {
        @NotNull
        MimeMessage assemble(@NotNull Session session, @NotNull OutgoingMail mail)
                throws MessagingException, UnsupportedEncodingException;
    }

    /** A refused command: the stage ({@code MAIL FROM}, {@code RCPT TO}, {@code DATA}) and the reply code. */
    private record Refusal(@NotNull String stage, int code) {
        boolean atMessageStage() {
            return stage.equals("RCPT TO") || stage.equals("DATA");
        }
    }

    /** The server failure that ends a batch: the full text for the result, the text safe to log. */
    private record Halt(@NotNull String text, @NotNull String logText) {}

    /**
     * A message whose {@code Message-ID} comes from the outbox row id instead of the Jakarta Mail default
     * (MAIL-CONNECTOR-10, MAIL-CONNECTOR-13).
     */
    private static final class RowMimeMessage extends MimeMessage {

        private final @NotNull String messageId;

        RowMimeMessage(@NotNull Session session, long rowId) {
            super(session);
            this.messageId = "<kekrop-mail-" + rowId + "@" + MESSAGE_ID_DOMAIN + ">";
        }

        @Override
        protected void updateMessageID() throws MessagingException {
            setHeader("Message-ID", messageId);
        }
    }
}
