package org.kekrop.mail.smtp;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.SSLSocketFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.kekrop.mail.KekropMailMessage;
import org.kekrop.mail.MailTestBootstrap;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;
import org.kekrop.mail.smtp.ScriptedSmtpServer.Mode;

/**
 * The SMTP connector against the in-process scripted server (MAIL-CONNECTOR-15): the success path, every
 * security mode, the stage and reply-class matrix, the message layout, the {@code Message-ID}, the extra
 * headers and the log content.
 */
@Timeout(60)
class SmtpConnectorTest {

    private static final String LOCALHOST = "127.0.0.1";
    private static final String RECIPIENT = "victim@example.org";

    private ScriptedSmtpServer server;

    @BeforeEach
    void startModule() {
        MailTestBootstrap.start(settings(1, SmtpSecurity.NONE, "", "", 5));
    }

    @AfterEach
    void stop() throws IOException {
        MailTestBootstrap.stop();
        if (server != null) {
            server.close();
        }
    }

    private static @NotNull KekropMailSettings settings(
            int port,
            @NotNull SmtpSecurity security,
            @NotNull String username,
            @NotNull String password,
            int timeoutSeconds) {
        return new KekropMailSettings(
                LOCALHOST,
                port,
                security,
                username,
                password,
                timeoutSeconds,
                "noreply@example.org",
                "",
                "default",
                KekropMailSettings.DEFAULT_MAX_BODY_SIZE,
                KekropMailSettings.DEFAULT_KEEP_BODY,
                KekropMailSettings.DEFAULT_POLL_INTERVAL_SECONDS,
                KekropMailSettings.DEFAULT_BATCH_SIZE,
                KekropMailSettings.DEFAULT_LEASE_SECONDS,
                KekropMailSettings.DEFAULT_RETRY_INITIAL_DELAY_SECONDS,
                KekropMailSettings.DEFAULT_RETRY_MAX_DELAY_SECONDS);
    }

    private void serve(@NotNull Mode mode) throws IOException {
        server = ScriptedSmtpServer.start(mode);
    }

    private static @NotNull SmtpConnector connector(@NotNull KekropMailSettings settings)
            throws IOException {
        return new SmtpConnector(settings, TestTls.context().getSocketFactory(), null, null);
    }

    private static @NotNull OutgoingMail mail(long rowId) {
        return new OutgoingMail(
                rowId,
                KekropMailMessage.builder()
                        .to(RECIPIENT)
                        .subject("Subject " + rowId)
                        .text("Body " + rowId)
                        .build());
    }

    private static @NotNull List<OutgoingMail> batch(long... rowIds) {
        List<OutgoingMail> batch = new ArrayList<>();
        for (long rowId : rowIds) {
            batch.add(mail(rowId));
        }
        return batch;
    }

    private static @NotNull List<OutcomeKind> kinds(@NotNull SmtpBatchResult result) {
        return result.outcomes().stream().map(MailOutcome::kind).toList();
    }

    private static @NotNull MimeMessage parse(@NotNull ScriptedSmtpServer.Received received)
            throws MessagingException {
        return new MimeMessage(
                Session.getInstance(new Properties()),
                new ByteArrayInputStream(received.data().getBytes(StandardCharsets.UTF_8)));
    }

    // Pins: MAIL-CONNECTOR-1
    @Test
    void aBatchGoesOverOneConnectionAndEveryMessageIsSent() throws Exception {
        serve(Mode.PLAIN);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                        .send(batch(1, 2, 3));

        assertThat(result.hasServerFailure()).isFalse();
        assertThat(result.outcomes()).extracting(MailOutcome::rowId).containsExactly(1L, 2L, 3L);
        assertThat(kinds(result)).containsOnly(OutcomeKind.SENT);
        assertThat(server.connections()).isEqualTo(1);
        assertThat(server.received()).hasSize(3);
        assertThat(server.commands()).endsWith("QUIT");
    }

    // Pins: MAIL-CONNECTOR-1
    @Test
    void twoBatchesOpenTwoConnectionsAndAnEmptyBatchOpensNone() throws Exception {
        serve(Mode.PLAIN);
        SmtpConnector connector = connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5));

        assertThat(connector.send(List.of()).outcomes()).isEmpty();
        assertThat(server.connections()).isZero();
        connector.send(batch(1));
        connector.send(batch(2));

        assertThat(server.connections()).isEqualTo(2);
    }

    // Pins: MAIL-CONNECTOR-2
    @Test
    void securityNoneSendsOverAPlainConnection() throws Exception {
        serve(Mode.PLAIN);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        assertThat(server.tlsSessions()).isZero();
    }

    // Pins: MAIL-CONNECTOR-2
    @Test
    void securityStarttlsUpgradesBeforeAnythingIsSent() throws Exception {
        serve(Mode.STARTTLS);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.STARTTLS, "", "", 5)).send(batch(1));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        assertThat(server.tlsSessions()).isEqualTo(1);
        assertThat(server.commands()).containsSubsequence("EHLO", "STARTTLS", "EHLO", "MAIL");
    }

    // Pins: MAIL-CONNECTOR-2
    @Test
    void securityTlsOpensTheConnectionAlreadyInsideTls() throws Exception {
        serve(Mode.IMPLICIT_TLS);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.TLS, "", "", 5)).send(batch(1));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        assertThat(server.tlsSessions()).isEqualTo(1);
        assertThat(server.commands()).doesNotContain("STARTTLS");
    }

    // Pins: MAIL-CONNECTOR-2, MAIL-CONNECTOR-6
    @Test
    void starttlsAgainstAServerWithoutTheUpgradeIsATlsFailureNeverAPlainFallBack()
            throws Exception {
        serve(Mode.PLAIN);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.STARTTLS, "", "", 5)).send(batch(1));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
        assertThat(server.received()).isEmpty();
        assertThat(server.commands()).doesNotContain("MAIL");
    }

    // Pins: MAIL-CONNECTOR-2, MAIL-CONNECTOR-6
    @Test
    void securityTlsAgainstAPlainServerFailsTheHandshake() throws Exception {
        serve(Mode.PLAIN);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.TLS, "", "", 5)).send(batch(1));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
    }

    // Pins: MAIL-CONNECTOR-3, MAIL-CONNECTOR-6
    @Test
    void aServerThatNeverGreetsTimesOutAfterTheConfiguredSecondsAsAServerFailure()
            throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.CONNECT.equals(stage) ? ScriptedSmtpServer.HANG : null);
        long start = System.nanoTime();

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 1)).send(batch(1));

        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
        assertThat(elapsedMillis).isBetween(900L, 10_000L);
    }

    // Pins: MAIL-CONNECTOR-3, MAIL-CONNECTOR-6, MAIL-CONNECTOR-7
    @Test
    void aServerThatStopsAnsweringMidBatchTimesOutKeepingTheSentMessages() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 1 ? ScriptedSmtpServer.HANG : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 1))
                        .send(batch(1, 2, 3));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).extracting(MailOutcome::rowId).containsExactly(1L);
        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
    }

    // Pins: MAIL-CONNECTOR-4
    @Test
    void aNonEmptyUsernameAuthenticatesBeforeTheFirstMessage() throws Exception {
        serve(Mode.PLAIN);
        server.requireAuth("relay-user", "relay-secret");

        SmtpBatchResult result =
                connector(
                                settings(
                                        server.port(),
                                        SmtpSecurity.NONE,
                                        "relay-user",
                                        "relay-secret",
                                        5))
                        .send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT, OutcomeKind.SENT);
        assertThat(server.commands()).containsSubsequence("EHLO", "AUTH", "MAIL");
        assertThat(server.commands().stream().filter("AUTH"::equals)).hasSize(1);
    }

    // Pins: MAIL-CONNECTOR-4
    @Test
    void anEmptyUsernameAttemptsNoAuthenticationEvenWhenTheServerOffersIt() throws Exception {
        serve(Mode.PLAIN);
        server.advertiseAuthOnly();

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "unused", 5))
                        .send(batch(1));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        assertThat(server.commands()).doesNotContain("AUTH");
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-7
    @Test
    void aRejectedAuthenticationIsAServerFailureCarryingTheReplyAndSendsNothing() throws Exception {
        serve(Mode.PLAIN);
        server.requireAuth("relay-user", "relay-secret");

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "relay-user", "wrong", 5))
                        .send(batch(1, 2));

        assertThat(result.serverFailure()).contains("535");
        assertThat(result.outcomes()).isEmpty();
        assertThat(server.commands()).doesNotContain("MAIL");
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-7
    @Test
    void aRefusedConnectionIsAServerFailureWithNoOutcome() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        SmtpBatchResult result =
                connector(settings(closedPort, SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.serverFailure()).isNotBlank();
        assertThat(result.outcomes()).isEmpty();
    }

    // Pins: MAIL-CONNECTOR-6
    @Test
    void aRejectingGreetingIsAServerFailure() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.CONNECT.equals(stage) ? "554 5.3.2 no service here" : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-7
    @Test
    void aPermanentMailFromRefusalIsAServerFailureAndTheRestOfTheBatchIsNotAttempted()
            throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.MAIL.equals(stage) && tx == 1
                        ? "550 5.7.1 sender not allowed"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                        .send(batch(1, 2, 3));

        assertThat(result.serverFailure()).contains("550 5.7.1 sender not allowed");
        assertThat(result.outcomes()).extracting(MailOutcome::rowId).containsExactly(1L);
        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        assertThat(server.transactions()).isEqualTo(2);
        assertThat(server.received()).hasSize(1);
    }

    // Pins: MAIL-CONNECTOR-6
    @Test
    void aTemporaryMailFromRefusalIsAlsoAServerFailureWhateverTheCode() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.MAIL.equals(stage) ? "451 4.3.0 try later" : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(result.serverFailure()).contains("451 4.3.0 try later");
        assertThat(result.outcomes()).isEmpty();
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-7
    @Test
    void aConnectionThatBreaksMidBatchIsAServerFailureAndKeepsTheSentMessages() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 1 ? ScriptedSmtpServer.DROP : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                        .send(batch(1, 2, 3));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.serverFailure()).isNotBlank();
        assertThat(result.outcomes()).extracting(MailOutcome::rowId).containsExactly(1L);
        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFourxxAtRcptToIsATemporaryFailureAndTheBatchContinuesOnTheSameConnection()
            throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 1 ? "450 4.2.1 mailbox busy" : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                        .send(batch(1, 2, 3));

        assertThat(kinds(result))
                .containsExactly(OutcomeKind.SENT, OutcomeKind.TEMPORARY, OutcomeKind.SENT);
        assertThat(result.outcomes().get(1).reply()).contains("450 4.2.1 mailbox busy");
        assertThat(result.hasServerFailure()).isFalse();
        assertThat(server.connections()).isEqualTo(1);
        assertThat(server.received()).hasSize(2);
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFivexxAtRcptToIsAPermanentFailureCarryingTheReply() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 0
                        ? "550 5.1.1 no such mailbox"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.PERMANENT, OutcomeKind.SENT);
        assertThat(result.outcomes().getFirst().reply()).contains("550 5.1.1 no such mailbox");
        assertThat(server.connections()).isEqualTo(1);
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFourxxOnTheDataCommandIsATemporaryFailure() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.DATA.equals(stage) && tx == 0
                        ? "452 4.3.1 insufficient storage"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.TEMPORARY, OutcomeKind.SENT);
        assertThat(result.outcomes().getFirst().reply()).contains("452 4.3.1 insufficient storage");
        assertThat(server.connections()).isEqualTo(1);
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFivexxOnTheDataCommandIsAPermanentFailure() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.DATA.equals(stage) && tx == 0
                        ? "554 5.3.0 transaction failed"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.PERMANENT, OutcomeKind.SENT);
        assertThat(result.outcomes().getFirst().reply()).contains("554 5.3.0 transaction failed");
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFourxxAfterTheMessageDataIsATemporaryFailure() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.DATA_END.equals(stage) && tx == 1
                        ? "451 4.7.1 greylisted"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                        .send(batch(1, 2, 3));

        assertThat(kinds(result))
                .containsExactly(OutcomeKind.SENT, OutcomeKind.TEMPORARY, OutcomeKind.SENT);
        assertThat(result.outcomes().get(1).reply()).contains("451 4.7.1 greylisted");
        assertThat(server.connections()).isEqualTo(1);
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aFivexxAfterTheMessageDataIsAPermanentFailure() throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.DATA_END.equals(stage) && tx == 0
                        ? "552 5.2.3 message too large"
                        : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.PERMANENT, OutcomeKind.SENT);
        assertThat(result.outcomes().getFirst().reply()).contains("552 5.2.3 message too large");
    }

    // Pins: MAIL-CONNECTOR-8
    @Test
    void aServerWideConditionReportedAtRcptToStaysAMessageFailureWithNoProviderTable()
            throws Exception {
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) ? "452 4.2.2 daily quota exceeded" : null);

        SmtpBatchResult result =
                connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(batch(1, 2));

        assertThat(kinds(result)).containsExactly(OutcomeKind.TEMPORARY, OutcomeKind.TEMPORARY);
        assertThat(result.hasServerFailure()).isFalse();
    }

    // Pins: MAIL-CONNECTOR-9, MAIL-CONNECTOR-14
    @Test
    void aTextAndHtmlMessageIsAUtf8MultipartAlternativeWithTheTextFirstAndTheSenderFromTheSettings()
            throws Exception {
        serve(Mode.PLAIN);
        KekropMailSettings named =
                new KekropMailSettings(
                        LOCALHOST,
                        server.port(),
                        SmtpSecurity.NONE,
                        "",
                        "",
                        5,
                        "noreply@example.org",
                        "Kekrop Mailer",
                        "default",
                        KekropMailSettings.DEFAULT_MAX_BODY_SIZE,
                        false,
                        5,
                        10,
                        300,
                        60,
                        3600);
        OutgoingMail mail =
                new OutgoingMail(
                        7,
                        KekropMailMessage.builder()
                                .to(RECIPIENT)
                                .subject("Zażółć gęślą")
                                .text("Plain é text")
                                .html("<p>Html é body</p>")
                                .build());

        SmtpBatchResult result = connector(named).send(List.of(mail));

        assertThat(kinds(result)).containsExactly(OutcomeKind.SENT);
        MimeMessage wire = parse(server.received().getFirst());
        assertThat(wire.getContentType()).startsWith("multipart/alternative");
        Multipart parts = (Multipart) wire.getContent();
        assertThat(parts.getCount()).isEqualTo(2);
        assertThat(parts.getBodyPart(0).getContentType())
                .startsWith("text/plain")
                .containsIgnoringCase("utf-8");
        assertThat(parts.getBodyPart(0).getContent()).isEqualTo("Plain é text");
        assertThat(parts.getBodyPart(1).getContentType())
                .startsWith("text/html")
                .containsIgnoringCase("utf-8");
        assertThat(parts.getBodyPart(1).getContent()).isEqualTo("<p>Html é body</p>");
        assertThat(wire.getSubject()).isEqualTo("Zażółć gęślą");
        Address from = wire.getFrom()[0];
        assertThat(((InternetAddress) from).getAddress()).isEqualTo("noreply@example.org");
        assertThat(((InternetAddress) from).getPersonal()).isEqualTo("Kekrop Mailer");
        assertThat(
                        ((InternetAddress) wire.getRecipients(MimeMessage.RecipientType.TO)[0])
                                .getAddress())
                .isEqualTo(RECIPIENT);
    }

    // Pins: MAIL-CONNECTOR-9, MAIL-CONNECTOR-14
    @Test
    void aTextOnlyMessageHasOnePlainPartAndAnHtmlOnlyMessageOneHtmlPartAndNoDisplayNameWhenEmpty()
            throws Exception {
        serve(Mode.PLAIN);
        OutgoingMail textOnly =
                new OutgoingMail(
                        1,
                        KekropMailMessage.builder()
                                .to(RECIPIENT)
                                .subject("T")
                                .text("only text")
                                .build());
        OutgoingMail htmlOnly =
                new OutgoingMail(
                        2,
                        KekropMailMessage.builder()
                                .to(RECIPIENT)
                                .subject("H")
                                .html("<b>only html</b>")
                                .build());

        connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5))
                .send(List.of(textOnly, htmlOnly));

        MimeMessage first = parse(server.received().getFirst());
        MimeMessage second = parse(server.received().get(1));
        assertThat(first.getContentType()).startsWith("text/plain").containsIgnoringCase("utf-8");
        assertThat(first.getContent().toString().stripTrailing()).isEqualTo("only text");
        assertThat(second.getContentType()).startsWith("text/html").containsIgnoringCase("utf-8");
        assertThat(second.getContent().toString().stripTrailing()).isEqualTo("<b>only html</b>");
        assertThat(((InternetAddress) first.getFrom()[0]).getPersonal()).isNull();
    }

    // Pins: MAIL-CONNECTOR-10, MAIL-CONNECTOR-13
    @Test
    void theMessageIdComesFromTheRowIdAloneAndIsIdenticalOnEverySendOfThatRow() throws Exception {
        serve(Mode.PLAIN);
        SmtpConnector connector = connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5));

        connector.send(batch(42));
        connector.send(
                List.of(
                        new OutgoingMail(
                                42,
                                KekropMailMessage.builder()
                                        .to("other@example.org")
                                        .subject("Another subject")
                                        .text("Another body")
                                        .build())));
        connector.send(batch(43));

        String first = parse(server.received().getFirst()).getMessageID();
        String second = parse(server.received().get(1)).getMessageID();
        String other = parse(server.received().get(2)).getMessageID();
        assertThat(first).isEqualTo("<kekrop-mail-42@kekrop-mail.invalid>");
        assertThat(second).isEqualTo(first);
        assertThat(other).isEqualTo("<kekrop-mail-43@kekrop-mail.invalid>").isNotEqualTo(first);
        assertThat(
                        server.received()
                                .getFirst()
                                .data()
                                .lines()
                                .filter(l -> l.startsWith("Message-ID:")))
                .hasSize(1);
    }

    // Pins: MAIL-CONNECTOR-11
    @Test
    void anExtraHeaderReachesTheWireUnchangedAndNoProviderHeaderIsAdded() throws Exception {
        serve(Mode.PLAIN);
        OutgoingMail mail =
                new OutgoingMail(
                        1,
                        KekropMailMessage.builder()
                                .to(RECIPIENT)
                                .subject("S")
                                .text("B")
                                .header("X-Idempotency-Key", "key-0042 / a=b;c")
                                .header("List-Unsubscribe", "<mailto:unsub@example.org>")
                                .build());

        connector(settings(server.port(), SmtpSecurity.NONE, "", "", 5)).send(List.of(mail));

        List<String> lines = server.received().getFirst().data().lines().toList();
        assertThat(lines)
                .contains(
                        "X-Idempotency-Key: key-0042 / a=b;c",
                        "List-Unsubscribe: <mailto:unsub@example.org>");
        assertThat(lines.stream().filter(l -> l.toLowerCase().startsWith("x-")).toList())
                .containsExactly("X-Idempotency-Key: key-0042 / a=b;c");
    }

    // Pins: MAIL-CONNECTOR-12
    @Test
    void noLogLineCarriesABodyThePasswordARecipientOrASubject() throws Exception {
        List<String> logged = new CopyOnWriteArrayList<>();
        serve(Mode.PLAIN);
        server.requireAuth("relay-user", "pw-s3cr3t-value");
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 1 ? "550 5.1.1 rejected" : null);
        OutgoingMail secret =
                new OutgoingMail(
                        1,
                        KekropMailMessage.builder()
                                .to("secret.person@example.org")
                                .subject("Confidential subject line")
                                .text("Top secret body words")
                                .build());
        OutgoingMail rejected =
                new OutgoingMail(
                        2,
                        KekropMailMessage.builder()
                                .to("other.person@example.org")
                                .subject("Another confidential subject")
                                .text("More secret body words")
                                .build());
        new SmtpConnector(
                        settings(
                                server.port(),
                                SmtpSecurity.NONE,
                                "relay-user",
                                "pw-s3cr3t-value",
                                5),
                        null,
                        logged::add,
                        null)
                .send(List.of(secret, rejected));
        // And a server failure path: wrong password.
        new SmtpConnector(
                        settings(
                                server.port(),
                                SmtpSecurity.NONE,
                                "relay-user",
                                "wrong-pw-value",
                                5),
                        null,
                        logged::add,
                        null)
                .send(List.of(secret));

        assertThat(logged).isNotEmpty();
        String all = String.join(" | ", logged);
        assertThat(all)
                .contains("row 2")
                .doesNotContain(
                        "pw-s3cr3t-value",
                        "wrong-pw-value",
                        "secret.person",
                        "other.person",
                        "Confidential subject",
                        "Another confidential",
                        "Top secret",
                        "More secret");
    }

    // Pins: MAIL-CONNECTOR-5, MAIL-CONNECTOR-12
    @Test
    void aMessageThatCannotBeAssembledIsAPermanentFailureOfThatMessageAloneWithTheClassNameAsText()
            throws Exception {
        serve(Mode.PLAIN);
        List<String> logged = new CopyOnWriteArrayList<>();
        SmtpConnector.Assembler failingOnRowTwo =
                (session, mail) -> {
                    if (mail.rowId() == 2) {
                        // The exception text quotes the recipient, as a parser's message does.
                        throw new MessagingException("Bad address " + mail.message().recipient());
                    }
                    MimeMessage mime = new MimeMessage(session);
                    mime.setFrom(new InternetAddress("noreply@example.org"));
                    mime.setRecipient(Message.RecipientType.TO, new InternetAddress(RECIPIENT));
                    mime.setSubject("Subject");
                    mime.setText("Body");
                    mime.saveChanges();
                    return mime;
                };

        SmtpBatchResult result =
                new SmtpConnector(
                                settings(server.port(), SmtpSecurity.NONE, "", "", 5),
                                null,
                                logged::add,
                                failingOnRowTwo)
                        .send(batch(1, 2, 3));

        assertThat(kinds(result))
                .containsExactly(OutcomeKind.SENT, OutcomeKind.PERMANENT, OutcomeKind.SENT);
        assertThat(result.hasServerFailure()).isFalse();
        assertThat(result.outcomes().get(1).reply()).isEqualTo("jakarta.mail.MessagingException");
        assertThat(server.connections()).isEqualTo(1);
        assertThat(server.received()).hasSize(2);
        assertThat(String.join(" | ", logged)).contains("row 2").doesNotContain(RECIPIENT);
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-12
    @Test
    void aReplyOutsideFourxxAndFivexxAtDataIsAServerFailureLoggedByStageAndCodeOnly()
            throws Exception {
        List<String> logged = new CopyOnWriteArrayList<>();
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.DATA.equals(stage) && tx == 1
                        ? "250 2.0.0 unexpected for victim@example.org"
                        : null);

        SmtpBatchResult result =
                new SmtpConnector(
                                settings(server.port(), SmtpSecurity.NONE, "", "", 5),
                                null,
                                logged::add,
                                null)
                        .send(batch(1, 2, 3));

        assertThat(result.serverFailure()).contains("250 2.0.0 unexpected for victim@example.org");
        assertThat(result.outcomes()).extracting(MailOutcome::rowId).containsExactly(1L);
        String all = String.join(" | ", logged);
        assertThat(all)
                .contains("reply code 250 at DATA of row 2")
                .doesNotContain("victim@example.org")
                .doesNotContain("unexpected");
    }

    // Pins: MAIL-CONNECTOR-6, MAIL-CONNECTOR-12
    @Test
    void aReplyOutsideFourxxAndFivexxAtRcptToIsAServerFailureLoggedByStageAndCodeOnly()
            throws Exception {
        List<String> logged = new CopyOnWriteArrayList<>();
        serve(Mode.PLAIN);
        server.script((stage, tx) ->
                ScriptedSmtpServer.RCPT.equals(stage) && tx == 0
                        ? "350 3.0.0 odd for victim@example.org"
                        : null);

        SmtpBatchResult result =
                new SmtpConnector(
                                settings(server.port(), SmtpSecurity.NONE, "", "", 5),
                                null,
                                logged::add,
                                null)
                        .send(batch(1, 2));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
        assertThat(String.join(" | ", logged))
                .contains("reply code 350 at RCPT TO of row 1")
                .doesNotContain("victim@example.org");
    }

    // Pins: MAIL-CONNECTOR-2, MAIL-CONNECTOR-6
    @Test
    void implicitTlsWithTheDefaultTrustRejectsASelfSignedServerCertificate() throws Exception {
        serve(Mode.IMPLICIT_TLS);

        SmtpBatchResult result =
                new SmtpConnector(settings(server.port(), SmtpSecurity.TLS, "", "", 5))
                        .send(batch(1));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
        assertThat(server.commands()).doesNotContain("MAIL");
    }

    // Pins: MAIL-CONNECTOR-2, MAIL-CONNECTOR-6
    @Test
    void starttlsWithTheDefaultTrustRejectsASelfSignedServerCertificate() throws Exception {
        serve(Mode.STARTTLS);

        SmtpBatchResult result =
                new SmtpConnector(settings(server.port(), SmtpSecurity.STARTTLS, "", "", 5))
                        .send(batch(1));

        assertThat(result.hasServerFailure()).isTrue();
        assertThat(result.outcomes()).isEmpty();
        assertThat(server.commands()).doesNotContain("MAIL");
    }

    // Pins: MAIL-CONNECTOR-2, MAIL-CONNECTOR-6
    @Test
    void aTrustedCertificateThatDoesNotNameTheHostFailsTheHandshakeInBothTlsModes()
            throws Exception {
        SSLSocketFactory trustsOtherHost = TestTls.context(TestTls.OTHER_HOST).getSocketFactory();
        for (Mode mode : new Mode[] {Mode.IMPLICIT_TLS, Mode.STARTTLS}) {
            try (ScriptedSmtpServer other = ScriptedSmtpServer.start(mode, TestTls.OTHER_HOST)) {
                SmtpSecurity security =
                        mode == Mode.IMPLICIT_TLS ? SmtpSecurity.TLS : SmtpSecurity.STARTTLS;

                // The certificate is trusted, but it names other.example and the connector dials
                // 127.0.0.1.
                SmtpBatchResult result =
                        new SmtpConnector(
                                        settings(other.port(), security, "", "", 5),
                                        trustsOtherHost,
                                        null,
                                        null)
                                .send(batch(1));

                assertThat(result.hasServerFailure()).as(mode.name()).isTrue();
                assertThat(result.outcomes()).as(mode.name()).isEmpty();
                assertThat(other.commands()).as(mode.name()).doesNotContain("MAIL");
            }
        }
    }
}
