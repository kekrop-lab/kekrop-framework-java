package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.config.KekropMailSettings;

/**
 * The time precision of the next-attempt stamp {@code KekropMail.enqueue} writes, against a real PostgreSQL.
 */
class KekropMailEnqueuePrecisionIT {

    private static final String DATABASE_NAME = "mail-precision-it";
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
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(
                                KekropMailSettings.class,
                                MailTestSettings.of(
                                        DATABASE_NAME, KekropMailSettings.DEFAULT_MAX_BODY_SIZE))
                        .build();
        module.init(registry);
    }

    @AfterEach
    void stopModule() {
        module.stopping();
        module.shutdown();
    }

    // Pins: MAIL-ENQUEUE-1, MAIL-OUTBOX-3
    @Test
    void theStoredNextAttemptTimeIsTheClockInstantTruncatedToMicrosAndNeverAfterIt(
            KekropDatabase database) {
        KekropMailMessage message =
                KekropMailMessage.builder()
                        .to("user@example.org")
                        .subject("Precision")
                        .text("body")
                        .build();

        // PostgreSQL rounds a sub-microsecond value, possibly up; an untruncated stamp would then
        // lie in the
        // future of the next claim's microsecond clock. Each instant below rounds UP when stored
        // untruncated.
        List<Instant> clockInstants =
                List.of(
                        Instant.parse("2026-11-06T18:48:10.179999999Z"),
                        Instant.parse("2026-11-06T18:48:10.179000500Z"),
                        Instant.parse("2026-11-06T18:48:10.999999999Z"));
        for (Instant clockInstant : clockInstants) {
            KekropMail.enqueue(message, Clock.fixed(clockInstant, ZoneOffset.UTC));
            List<KekropRow> rows = database.query("select * from " + OUTBOX + " order by id");
            Instant stored = rows.getLast().getInstant("next_attempt_at");

            assertThat(stored).isEqualTo(clockInstant.truncatedTo(ChronoUnit.MICROS));
            assertThat(stored).isBeforeOrEqualTo(clockInstant);
        }
    }
}
