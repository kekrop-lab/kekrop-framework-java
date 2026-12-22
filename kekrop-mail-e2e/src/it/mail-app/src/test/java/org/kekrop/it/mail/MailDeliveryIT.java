package org.kekrop.it.mail;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.mail.KekropMail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The application against the real PostgreSQL and the real Mailpit: a committed enqueue arrives with every
 * property of the message, a rolled-back one never does, and the outbox table shows the delivery
 * (MAIL-E2E-DELIVERY-1 to MAIL-E2E-DELIVERY-3). Every assertion reads Mailpit's HTTP API or the outbox table.
 */
class MailDeliveryIT {

    private static MailE2eEnvironment environment;
    private static MailpitClient mailpit;
    private static RunningApp app;

    @BeforeAll
    static void startApplication() {
        environment = MailE2eEnvironment.fromEnvironment();
        mailpit = new MailpitClient(environment);
        app = RunningApp.start(environment, environment.mailpitHost(), environment.mailpitSmtp());
    }

    @AfterAll
    static void stopApplication() {
        if (app != null) {
            app.close();
        }
    }

    /** A clean outbox and a clean Mailpit, so an earlier scenario cannot satisfy a later assertion. */
    @BeforeEach
    void cleanState() {
        app.clearOutbox();
        mailpit.deleteAll();
    }

    // Pins: MAIL-E2E-DELIVERY-1
    @Test
    void aCommittedMessageArrivesWithEveryPropertyOfTheMessage() {
        String subject = "committed " + System.nanoTime();
        KekropDatabase database = app.database();
        database.transaction(() -> KekropMail.enqueue(Notifications.welcome(subject)));

        JsonNode summary = awaitArrival(subject);

        long rowId = onlyRow().getLong("id");
        JsonNode full = mailpit.message(summary.path("ID").asText());
        assertThat(full.path("To").get(0).path("Address").asText()).isEqualTo(Notifications.RECIPIENT);
        assertThat(full.path("Subject").asText()).isEqualTo(subject);
        assertThat(full.path("Text").asText().strip()).isEqualTo(Notifications.TEXT);
        assertThat(full.path("HTML").asText().strip()).isEqualTo(Notifications.HTML);
        assertThat(full.path("From").path("Address").asText()).isEqualTo(RunningApp.FROM);
        assertThat(full.path("From").path("Name").asText()).isEqualTo(RunningApp.FROM_NAME);

        var headers = mailpit.headers(summary.path("ID").asText());
        assertThat(headers.get("Message-ID"))
                .as("the Message-ID is computed from the outbox row id alone")
                .containsExactly("<kekrop-mail-" + rowId + "@kekrop-mail.invalid>");
        assertThat(headers.get(Notifications.EXTRA_HEADER)).containsExactly(Notifications.EXTRA_VALUE);
    }

    // Pins: MAIL-E2E-DELIVERY-2
    @Test
    void aRolledBackMessageNeverArrivesAndLeavesNoRow() {
        String lost = "rolled back " + System.nanoTime();
        String kept = "committed after " + System.nanoTime();
        KekropDatabase database = app.database();

        assertThatThrownBy(() -> database.transaction(() -> {
            KekropMail.enqueue(Notifications.welcome(lost));
            throw new IllegalStateException("registration failed");
        })).isInstanceOf(IllegalStateException.class).hasMessage("registration failed");
        // Its own committed insert, outside any transaction (MAIL-E2E-DELIVERY-2).
        KekropMail.enqueue(Notifications.welcome(kept));

        // The later message has arrived, so the sender has run since the rollback: the absence below is a
        // result, not the sender merely not having run yet.
        awaitArrival(kept);
        assertThat(mailpit.findBySubject(lost)).as("Mailpit holds nothing for the rolled-back message").isEmpty();
        assertThat(database.query("select id from " + RunningApp.OUTBOX_TABLE + " where subject = ?", lost))
                .as("the outbox holds no row for the rolled-back message").isEmpty();
    }

    // Pins: MAIL-E2E-DELIVERY-3
    @Test
    void theOutboxTableCarriesTheApplicationPrefixAndADeliveredRowEndsSentWithItsBodyErased() {
        KekropDatabase database = app.database();
        // The database may hold other applications' outbox tables (the job's earlier modules share it), so
        // the table of THIS application's prefix is looked up by its exact name, not as the only match.
        List<KekropRow> tables = database.query("select table_name from information_schema.tables"
                + " where table_schema = current_schema() and table_name = ?", RunningApp.OUTBOX_TABLE);
        assertThat(tables).extracting(row -> row.getString("table_name"))
                .as("the outbox table under the application's table-name prefix")
                .containsExactly(RunningApp.OUTBOX_TABLE);

        String subject = "erased " + System.nanoTime();
        KekropMail.enqueue(Notifications.welcome(subject));
        awaitArrival(subject);

        // The row is written back after the relay accepted the message, so it is awaited too.
        KekropRow row = Await.until("the outbox row reaching SENT", () -> {
            KekropRow current = onlyRow();
            return "SENT".equals(current.getString("status")) ? Optional.of(current) : Optional.empty();
        });
        assertThat(row.getString("recipient")).isEqualTo(Notifications.RECIPIENT);
        assertThat(row.getString("subject")).isEqualTo(subject);
        assertThat(row.getString("text_body")).as("text erased (mail.outbox.keep-body is false)").isNull();
        assertThat(row.getString("html_body")).as("HTML erased").isNull();
        assertThat(row.getString("headers")).as("extra headers erased").isNull();
    }

    private static JsonNode awaitArrival(String subject) {
        return Await.until("Mailpit to receive the message '" + subject + "'", () -> mailpit.findBySubject(subject));
    }

    private static KekropRow onlyRow() {
        List<KekropRow> rows = app.database().query("select * from " + RunningApp.OUTBOX_TABLE);
        assertThat(rows).as("the clean outbox of this scenario holds exactly its own row").hasSize(1);
        return rows.get(0);
    }
}
