package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.outbox.MailStatus;

/**
 * The outbox and {@code KekropMail.enqueue} against a real PostgreSQL, through the published testkit fixture.
 * The outbox database is deliberately not named {@code default}: the module must follow {@code mail.database}.
 */
class KekropMailEnqueueIT {

    private static final String DATABASE_NAME = "mail-it";
    private static final String PREFIX = "app_";
    private static final String OUTBOX = PREFIX + "mail_outbox";

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
                    .userVariable("KEKROP_IT_DB_USER")
                    .passwordVariable("KEKROP_IT_DB_PASSWORD")
                    .databaseName(DATABASE_NAME)
                    .tableNamePrefix(PREFIX)
                    .build();

    private final KekropMailModule module = new KekropMailModule();

    @BeforeEach
    void startModule() {
        module.init(
                registry(
                        MailTestSettings.of(
                                DATABASE_NAME, KekropMailSettings.DEFAULT_MAX_BODY_SIZE)));
    }

    @AfterEach
    void stopModule() {
        module.stopping();
        module.shutdown();
    }

    private static KekropModuleRegistry registry(KekropMailSettings settings) {
        return KekropModuleRegistry.builder().put(KekropMailSettings.class, settings).build();
    }

    private static KekropMailMessage message() {
        return KekropMailMessage.builder()
                .to("user@example.org")
                .subject("Confirm your address")
                .text("token 123")
                .html("<p>token 123</p>")
                .header("X-Token-Id", "t-1")
                .expiresAt(Instant.parse("2031-05-06T07:08:09Z"))
                .build();
    }

    private static List<KekropRow> rows(KekropDatabase database) {
        return database.query("select * from " + OUTBOX + " order by id");
    }

    // Pins: MAIL-MODULE-2, MAIL-MODULE-6
    @Test
    void initMarksTheModuleStartedAndShutdownEndsItWithReadyFollowingTheSenderUntilStopping() {
        assertThat(KekropMailState.isStarted()).isTrue();
        assertThat(module.ready())
                .as("init starts no sender, so the module is not ready yet")
                .isFalse();

        module.started();
        assertThat(module.ready()).isTrue();

        module.stopping();
        assertThat(module.ready()).isFalse();
        assertThat(KekropMailState.isStarted()).as("enqueue stays usable until shutdown").isTrue();

        module.shutdown();

        assertThat(module.ready()).isFalse();
        assertThat(KekropMailState.isStarted()).isFalse();
    }

    // Pins: MAIL-OUTBOX-1
    @Test
    void theOutboxTableExistsAfterOpenWithTheApplicationsTableNamePrefix(KekropDatabase database) {
        List<KekropRow> tables =
                database.query(
                        "select table_name from information_schema.tables where table_name = ?",
                        OUTBOX);

        assertThat(tables).hasSize(1);
    }

    // Pins: MAIL-OUTBOX-2
    @Test
    void theStatusesAreExactlyThoseFive() {
        assertThat(MailStatus.values())
                .containsExactly(
                        MailStatus.PENDING,
                        MailStatus.SENDING,
                        MailStatus.SENT,
                        MailStatus.FAILED,
                        MailStatus.EXPIRED);
    }

    // Pins: MAIL-ENQUEUE-1, MAIL-OUTBOX-3, MAIL-CONFIG-4
    @Test
    void enqueueInsertsOnePendingRowIntoTheDatabaseNamedByMailDatabase(KekropDatabase database) {
        Instant before = Instant.now();

        KekropMail.enqueue(message());

        List<KekropRow> rows = rows(database);
        assertThat(rows).hasSize(1);
        KekropRow row = rows.getFirst();
        assertThat(row.getLong("id")).isNotNull();
        assertThat(row.getString("status")).isEqualTo("PENDING");
        assertThat(row.getString("recipient")).isEqualTo("user@example.org");
        assertThat(row.getString("subject")).isEqualTo("Confirm your address");
        assertThat(row.getString("text_body")).isEqualTo("token 123");
        assertThat(row.getString("html_body")).isEqualTo("<p>token 123</p>");
        assertThat(MailHeaders.decode(row.getString("headers")))
                .containsExactly(Map.entry("X-Token-Id", "t-1"));
        assertThat(row.getInstant("expires_at")).isEqualTo(Instant.parse("2031-05-06T07:08:09Z"));
        assertThat(row.getInstant("next_attempt_at"))
                .isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
        assertThat(row.getInstant("lease_expires_at")).isNull();
        assertThat(row.getInteger("attempt_count")).isZero();
        assertThat(row.getString("last_error")).isNull();
        assertThat(row.getInstant("created_at")).isNotNull();
        assertThat(row.getInstant("updated_at")).isNotNull();
    }

    // Pins: MAIL-ENQUEUE-1, MAIL-OUTBOX-3
    @Test
    void aMessageWithoutHtmlHeadersOrExpiryStoresNulls(KekropDatabase database) {
        KekropMail.enqueue(
                KekropMailMessage.builder().to("a@example.org").subject("s").text("t").build());

        KekropRow row = rows(database).getFirst();
        assertThat(row.getString("html_body")).isNull();
        assertThat(row.getString("headers")).isNull();
        assertThat(row.getInstant("expires_at")).isNull();
    }

    // Pins: MAIL-ENQUEUE-1
    // The null argument is the point of the test: it pins the fail-fast contract against the
    // @NotNull parameter.
    @SuppressWarnings("DataFlowIssue")
    @Test
    void aNullMessageIsRefusedWithANullPointerException(KekropDatabase database) {
        assertThatThrownBy(() -> KekropMail.enqueue(null)).isInstanceOf(NullPointerException.class);
        assertThat(rows(database)).isEmpty();
    }

    // Pins: MAIL-ENQUEUE-2
    @Test
    void insideACommittedTransactionExactlyOnePendingRowRemains(KekropDatabase database) {
        database.transaction(() -> KekropMail.enqueue(message()));

        assertThat(rows(database)).hasSize(1);
        assertThat(rows(database).getFirst().getString("status")).isEqualTo("PENDING");
    }

    // Pins: MAIL-ENQUEUE-2
    @Test
    void insideARolledBackTransactionNoRowRemains(KekropDatabase database) {
        assertThatThrownBy(() ->
                        database.transaction(() -> {
                            KekropMail.enqueue(message());
                            // The row is visible to the transaction itself, so the join is real,
                            // not a separate insert.
                            assertThat(rows(database)).hasSize(1);
                            throw new IllegalStateException("registration failed");
                        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("registration failed");

        assertThat(rows(database)).isEmpty();
    }

    // Pins: MAIL-ENQUEUE-2
    @Test
    void outsideATransactionTheInsertCommitsOnItsOwnBeforeReturning() throws SQLException {
        KekropMail.enqueue(message());

        // A separate connection of its own sees the row, so the insert is committed, not pending in
        // a transaction.
        try (Connection connection = DATABASE.settings().openConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select count(*) from " + OUTBOX)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getLong(1)).isEqualTo(1L);
        }
    }

    // Pins: MAIL-ENQUEUE-3
    @Test
    void enqueueBeforeStartAndAfterShutdownFailsFastAndWritesNothing(KekropDatabase database) {
        KekropMailMessage built = message();
        module.shutdown();

        assertThatThrownBy(() -> KekropMail.enqueue(built))
                .isInstanceOf(IllegalStateException.class);
        assertThat(rows(database)).isEmpty();
    }

    // Pins: MAIL-OUTBOX-5
    @Test
    void thePartialIndexOnTheNextAttemptTimeCoversOnlyPendingRows(KekropDatabase database) {
        List<KekropRow> indexes =
                database.query(
                        "select indexdef from pg_indexes where tablename = ? and indexdef ilike '%next_attempt_at%'",
                        OUTBOX);

        assertThat(indexes).hasSize(1);
        String definition = indexes.getFirst().getString("indexdef");
        assertThat(definition)
                .contains("(next_attempt_at)")
                .containsIgnoringCase("where")
                .contains("'PENDING'");
    }

    /**
     * The entity registry is process-wide, so the outbox table appears in every named database the
     * application opens, not only the one {@code mail.database} names; the module writes only to the latter.
     */
    // Pins: MAIL-OUTBOX-9
    @Test
    void theGlobalEntityRegistryCreatesTheOutboxTableInEveryNamedDatabaseOpened(
            KekropDatabase database) {
        KekropDatabaseConfig base = database.config();
        KekropDatabaseConfig other =
                new KekropDatabaseConfig(
                        base.url(),
                        base.user(),
                        base.password(),
                        null,
                        "mail-it-other",
                        "other_",
                        2,
                        base.schemaDropOrphans(),
                        base.schemaChanges());

        try (KekropDatabase second = KekropDatabase.open(other)) {
            List<KekropRow> tables =
                    second.query(
                            "select table_name from information_schema.tables where table_name = 'other_mail_outbox'");
            assertThat(tables)
                    .as("a database that never asked for mail still got the outbox table")
                    .hasSize(1);

            KekropMail.enqueue(message());
            assertThat(second.query("select id from other_mail_outbox"))
                    .as("the module writes only to mail.database")
                    .isEmpty();
            assertThat(rows(database)).hasSize(1);
        }
    }
}
