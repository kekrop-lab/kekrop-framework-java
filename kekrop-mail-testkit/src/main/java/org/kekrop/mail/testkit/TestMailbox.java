package org.kekrop.mail.testkit;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.mail.KekropMailMessage;
import org.kekrop.mail.MailSender;
import org.kekrop.mail.config.KekropMailSettings;

/**
 * The per-test handle of the mail test kit: {@link #queued()}, {@link #deliverAll()} and {@link #delivered()}.
 * Obtained as a parameter of a test, {@code @BeforeEach} or {@code @AfterEach} method. Rules:
 * MAIL-TESTKIT-MAILBOX-1 to MAIL-TESTKIT-MAILBOX-5.
 */
public final class TestMailbox {

    private final @NotNull KekropDatabase database;
    private final @NotNull CapturingConnector connector;
    private final @NotNull MailSender sender;
    private final @NotNull String table;

    TestMailbox(@NotNull KekropDatabase database, @NotNull KekropMailSettings settings) {
        this.database = Objects.requireNonNull(database, "database");
        this.connector = new CapturingConnector();
        this.sender =
                new MailSender(Objects.requireNonNull(settings, "settings"), database, connector);
        this.table = database.config().tableNamePrefix() + "mail_outbox";
    }

    /**
     * The messages waiting in the outbox (MAIL-TESTKIT-MAILBOX-2).
     *
     * @return an unmodifiable snapshot, empty (never {@code null}) when nothing waits
     * @throws IllegalStateException if the mail module is not started, or a stored headers column is
     *                               not in the documented format (MAIL-OUTBOX-8)
     */
    public @NotNull List<KekropMailMessage> queued() {
        List<KekropRow> rows =
                database.query("select * from " + table + " where status = 'PENDING' order by id");
        List<KekropMailMessage> messages = new ArrayList<>(rows.size());
        for (KekropRow row : rows) {
            KekropMailMessage.Builder builder =
                    KekropMailMessage.builder()
                            .to(row.getString("recipient"))
                            .subject(row.getString("subject"))
                            .text(row.getString("text_body"))
                            .html(row.getString("html_body"))
                            .expiresAt(row.getInstant("expires_at"));
            decodeHeaders(row.getString("headers"), builder);
            messages.add(builder.build());
        }
        return List.copyOf(messages);
    }

    /**
     * Runs the due queue once through the capturing connector (MAIL-TESTKIT-MAILBOX-3), on the calling
     * thread, and returns with every outcome written.
     *
     * @throws RuntimeException a database failure or other runtime failure of the pass propagates, as
     *                          {@code MailSender.processDueQueue()} documents
     */
    public void deliverAll() {
        sender.processDueQueue();
    }

    /**
     * What the capturing connector received (MAIL-TESTKIT-MAILBOX-4).
     *
     * @return an unmodifiable snapshot, never {@code null}
     */
    public @NotNull List<KekropMailMessage> delivered() {
        return connector.captured();
    }

    /**
     * Decodes the {@code headers} column: one line per header, the Base64 of the UTF-8 name, one space, the
     * Base64 of the UTF-8 value (MAIL-OUTBOX-8). The module's own codec is internal, so the documented column
     * format is read here.
     */
    private static void decodeHeaders(
            @Nullable String column, @NotNull KekropMailMessage.Builder builder) {
        if (column == null || column.isBlank()) {
            return;
        }
        Base64.Decoder decoder = Base64.getDecoder();
        for (String line : column.split("\n")) {
            int separator = line.indexOf(' ');
            if (separator < 0) {
                throw new IllegalStateException(
                        "A stored header line must be '<name> <value>' in Base64.");
            }
            builder.header(
                    new String(
                            decoder.decode(line.substring(0, separator)), StandardCharsets.UTF_8),
                    new String(
                            decoder.decode(line.substring(separator + 1)), StandardCharsets.UTF_8));
        }
    }
}
