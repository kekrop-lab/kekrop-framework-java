package org.kekrop.it.mail;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.mail.KekropMail;
import org.kekrop.metrics.KekropMetrics;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The application started while its relay does not answer (MAIL-E2E-DELIVERY-4). The relay address is a
 * loopback port with nothing on it ({@link LateRelay}); once a relay is opened on that very port the same
 * running application, never restarted, delivers to the real Mailpit.
 */
class MailRelayOutageIT {

    // Pins: MAIL-E2E-DELIVERY-4
    @Test
    void messagesStayPendingWhileTheRelayIsDownAndAreDeliveredWhenItComesUpWithoutARestart() {
        MailE2eEnvironment environment = MailE2eEnvironment.fromEnvironment();
        MailpitClient mailpit = new MailpitClient(environment);
        mailpit.deleteAll();

        try (LateRelay relay = new LateRelay(); RunningApp app = RunningApp.start(environment, LateRelay.HOST, relay.port())) {
            app.clearOutbox();
            String subject = "after the outage " + System.nanoTime();
            KekropMail.enqueue(Notifications.welcome(subject));

            // The sender has tried and failed once the gauge reads 0 (it starts at 1, MAIL-METRICS-4).
            Await.until("mail.server.up to report 0 for the unreachable relay", () -> serverUp() == 0.0
                    ? Optional.of(Boolean.TRUE) : Optional.empty());
            // The failed batch hands the row back after the gauge flips, so PENDING is awaited, not assumed.
            KekropRow pending = Await.until("the outbox row to be PENDING again", () -> {
                KekropRow current = onlyRow(app);
                return "PENDING".equals(current.getString("status")) ? Optional.of(current) : Optional.empty();
            });
            assertThat(pending.getInteger("attempt_count")).as("a relay failure touches no counter").isZero();
            assertThat(mailpit.findBySubject(subject)).as("nothing was delivered while the relay was down").isEmpty();

            relay.open(environment.mailpitHost(), environment.mailpitSmtp());

            Await.until("Mailpit to receive the held message", () -> mailpit.findBySubject(subject));
            KekropRow sent = Await.until("the outbox row reaching SENT", () -> {
                KekropRow current = onlyRow(app);
                return "SENT".equals(current.getString("status")) ? Optional.of(current) : Optional.empty();
            });
            assertThat(sent.getInteger("attempt_count")).isEqualTo(1);
            // The gauge flips a moment after the row is SENT, so it is awaited, not read once.
            Await.until("mail.server.up to report 1 for the relay that is up again", () -> serverUp() == 1.0
                    ? Optional.of(Boolean.TRUE) : Optional.empty());
        }
    }

    private static KekropRow onlyRow(RunningApp app) {
        var rows = app.database().query("select * from " + RunningApp.OUTBOX_TABLE);
        assertThat(rows).as("exactly the one message of this scenario").hasSize(1);
        return rows.get(0);
    }

    /** The value of the {@code mail_server_up} gauge in the process-wide scrape, or NaN before it exists. */
    private static double serverUp() {
        for (String line : KekropMetrics.scrape().split("\n")) {
            if (line.startsWith("mail_server_up ") || line.startsWith("mail_server_up{")) {
                return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
            }
        }
        return Double.NaN;
    }
}
