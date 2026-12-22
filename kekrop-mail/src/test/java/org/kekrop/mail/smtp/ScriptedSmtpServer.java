package org.kekrop.mail.smtp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The in-process SMTP server of the connector tests (MAIL-CONNECTOR-15): plain sockets, test scope only,
 * with a replaceable script that decides the reply to any stage so a test can make the server fail at
 * exactly one stage. It enforces the transaction order the way a real relay does (a second {@code MAIL FROM}
 * before the first transaction ended or was reset is refused with 503), so a connector that fails to reset
 * after a refused message shows up as a failing batch.
 */
final class ScriptedSmtpServer implements AutoCloseable {

    /** How the server accepts connections. */
    enum Mode {
        PLAIN,
        STARTTLS,
        IMPLICIT_TLS
    }

    /** The stage names a {@link Script} receives. */
    static final String CONNECT = "CONNECT";

    static final String EHLO = "EHLO";
    static final String AUTH = "AUTH";
    static final String MAIL = "MAIL";
    static final String RCPT = "RCPT";
    static final String DATA = "DATA";

    /** The reply to the end of the message data (the line with the single dot). */
    static final String DATA_END = "DATA_END";

    /** A script reply that closes the connection without answering. */
    static final String DROP = "<drop>";

    /** A script reply that never answers and keeps the connection open. */
    static final String HANG = "<hang>";

    /** Decides the reply of one stage. */
    @FunctionalInterface
    interface Script {
        /**
         * @param stage       one of the stage constants
         * @param transaction the zero-based index of the mail transaction the command belongs to
         * @return the full reply line, {@link #DROP}, {@link #HANG}, or {@code null} for the default reply
         */
        @Nullable
        String reply(@NotNull String stage, int transaction);
    }

    /** One accepted message as the server saw it. */
    record Received(
            @NotNull String mailFrom, @NotNull List<String> recipients, @NotNull String data) {}

    private final @NotNull Mode mode;
    private final @Nullable SSLContext sslContext;
    private final @NotNull ServerSocket serverSocket;
    private final @NotNull List<Socket> sockets = new CopyOnWriteArrayList<>();
    private final @NotNull List<Received> received = new CopyOnWriteArrayList<>();
    private final @NotNull List<String> commands = new CopyOnWriteArrayList<>();
    private final @NotNull AtomicInteger connections = new AtomicInteger();
    private final @NotNull AtomicInteger tlsSessions = new AtomicInteger();
    private final @NotNull AtomicInteger transactions = new AtomicInteger();
    private volatile @NotNull Script script = (stage, transaction) -> null;
    private volatile @Nullable String authUser;
    private volatile @Nullable String authPassword;
    private volatile boolean advertiseAuth;

    private ScriptedSmtpServer(@NotNull Mode mode, @Nullable SSLContext sslContext)
            throws IOException {
        this.mode = mode;
        this.sslContext = sslContext;
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        this.serverSocket =
                sslContext != null && mode == Mode.IMPLICIT_TLS
                        ? sslContext.getServerSocketFactory().createServerSocket(0, 50, loopback)
                        : new ServerSocket(0, 50, loopback);
        Thread acceptor = new Thread(this::acceptLoop, "scripted-smtp-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    static @NotNull ScriptedSmtpServer start(@NotNull Mode mode) throws IOException {
        return start(mode, TestTls.LOOPBACK);
    }

    /** Starts a server whose TLS identity is the given keystore resource of {@link TestTls}. */
    static @NotNull ScriptedSmtpServer start(@NotNull Mode mode, @NotNull String keystoreResource)
            throws IOException {
        return new ScriptedSmtpServer(
                mode, mode == Mode.PLAIN ? null : TestTls.context(keystoreResource));
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    void script(@NotNull Script script) {
        this.script = script;
    }

    /** Makes the server advertise AUTH PLAIN and demand these credentials before any mail transaction. */
    void requireAuth(@NotNull String user, @NotNull String password) {
        this.authUser = user;
        this.authPassword = password;
        this.advertiseAuth = true;
    }

    /** Makes the server advertise AUTH PLAIN without demanding it. */
    void advertiseAuthOnly() {
        this.advertiseAuth = true;
    }

    int connections() {
        return connections.get();
    }

    int tlsSessions() {
        return tlsSessions.get();
    }

    /** The mail transactions started ({@code MAIL FROM} commands seen). */
    int transactions() {
        return transactions.get();
    }

    @NotNull
    List<Received> received() {
        return List.copyOf(received);
    }

    /** The verb of every command line the server read, in order, across connections. */
    @NotNull
    List<String> commands() {
        return List.copyOf(commands);
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        for (Socket socket : sockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed by the session or the client.
            }
        }
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                sockets.add(socket);
                connections.incrementAndGet();
                Thread session = new Thread(() -> serve(socket), "scripted-smtp-session");
                session.setDaemon(true);
                session.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(@NotNull Socket initial) {
        try (initial) {
            Socket socket = initial;
            if (mode == Mode.IMPLICIT_TLS) {
                tlsSessions.incrementAndGet();
            }
            BufferedReader in = reader(socket);
            Writer out = writer(socket.getOutputStream());
            if (respond(out, socket, CONNECT, -1, "220 scripted ESMTP") == null) {
                return;
            }
            boolean secure = mode == Mode.IMPLICIT_TLS;
            boolean authenticated = false;
            boolean inTransaction = false;
            int transaction = -1;
            String mailFrom = "";
            List<String> recipients = new ArrayList<>();
            String line;
            while ((line = in.readLine()) != null) {
                commands.add(verb(line));
                String upper = line.toUpperCase(Locale.ROOT);
                if (upper.startsWith("EHLO") || upper.startsWith("HELO")) {
                    String ehlo = "250-scripted\r\n250-8BITMIME";
                    if (mode == Mode.STARTTLS && !secure) {
                        ehlo += "\r\n250-STARTTLS";
                    }
                    if (advertiseAuth) {
                        ehlo += "\r\n250-AUTH PLAIN";
                    }
                    ehlo += "\r\n250 SIZE 10485760";
                    if (respond(out, socket, EHLO, transaction, ehlo) == null) {
                        return;
                    }
                } else if (upper.startsWith("STARTTLS")) {
                    out.write("220 ready\r\n");
                    out.flush();
                    SSLContext context =
                            Objects.requireNonNull(sslContext, "STARTTLS needs an SSL context");
                    SSLSocket tls =
                            (SSLSocket)
                                    context.getSocketFactory()
                                            .createSocket(socket, null, socket.getPort(), true);
                    tls.setUseClientMode(false);
                    tls.startHandshake();
                    sockets.add(tls);
                    tlsSessions.incrementAndGet();
                    socket = tls;
                    in = reader(socket);
                    out = writer(socket.getOutputStream());
                    secure = true;
                } else if (upper.startsWith("AUTH")) {
                    String[] parts = line.split(" ");
                    String encoded;
                    if (parts.length >= 3) {
                        encoded = parts[2];
                    } else {
                        out.write("334 \r\n");
                        out.flush();
                        encoded = in.readLine();
                    }
                    String[] credentials =
                            new String(
                                            Base64.getDecoder().decode(encoded.trim()),
                                            StandardCharsets.UTF_8)
                                    .split("\0", -1);
                    boolean ok =
                            credentials.length == 3
                                    && credentials[1].equals(authUser)
                                    && credentials[2].equals(authPassword);
                    String reply =
                            respond(
                                    out,
                                    socket,
                                    AUTH,
                                    transaction,
                                    ok
                                            ? "235 2.7.0 authenticated"
                                            : "535 5.7.8 authentication failed");
                    if (reply == null) {
                        return;
                    }
                    authenticated = authenticated || (ok && reply.startsWith("235"));
                } else if (upper.startsWith("MAIL")) {
                    transaction = transactions.getAndIncrement();
                    String fallback;
                    if (authUser != null && !authenticated) {
                        fallback = "530 5.7.0 authentication required";
                    } else if (inTransaction) {
                        fallback = "503 5.5.1 nested MAIL command";
                    } else {
                        fallback = "250 2.1.0 ok";
                    }
                    String reply = respond(out, socket, MAIL, transaction, fallback);
                    if (reply == null) {
                        return;
                    }
                    if (reply.startsWith("250")) {
                        inTransaction = true;
                        mailFrom = line;
                        recipients = new ArrayList<>();
                    }
                } else if (upper.startsWith("RCPT")) {
                    String reply =
                            respond(
                                    out,
                                    socket,
                                    RCPT,
                                    transaction,
                                    inTransaction ? "250 2.1.5 ok" : "503 5.5.1 need MAIL first");
                    if (reply == null) {
                        return;
                    }
                    if (inTransaction && reply.startsWith("250")) {
                        recipients.add(line);
                    }
                } else if (upper.startsWith("DATA")) {
                    String reply =
                            respond(
                                    out,
                                    socket,
                                    DATA,
                                    transaction,
                                    inTransaction && !recipients.isEmpty()
                                            ? "354 go ahead"
                                            : "503 5.5.1 need RCPT first");
                    if (reply == null) {
                        return;
                    }
                    if (!reply.startsWith("354")) {
                        continue;
                    }
                    StringBuilder data = new StringBuilder();
                    String dataLine;
                    while ((dataLine = in.readLine()) != null && !dataLine.equals(".")) {
                        data.append(dataLine.startsWith("..") ? dataLine.substring(1) : dataLine)
                                .append("\r\n");
                    }
                    // The transaction is over whatever the reply is.
                    inTransaction = false;
                    String endReply =
                            respond(out, socket, DATA_END, transaction, "250 2.0.0 queued");
                    if (endReply == null) {
                        return;
                    }
                    if (endReply.startsWith("250")) {
                        received.add(new Received(mailFrom, recipients, data.toString()));
                    }
                } else if (upper.startsWith("RSET")) {
                    inTransaction = false;
                    out.write("250 2.0.0 reset\r\n");
                    out.flush();
                } else if (upper.startsWith("QUIT")) {
                    out.write("221 2.0.0 bye\r\n");
                    out.flush();
                    return;
                } else {
                    out.write("500 5.5.2 unknown command\r\n");
                    out.flush();
                }
            }
        } catch (IOException | RuntimeException e) {
            // A closed or reset connection ends the session; the test sees the effect, not the
            // server.
        }
    }

    /**
     * Writes the scripted reply for the stage, or the default when the script has none.
     *
     * @return the reply written, or {@code null} when the session must end (the script dropped the
     *         connection or hung it)
     */
    private @Nullable String respond(
            @NotNull Writer out,
            @NotNull Socket socket,
            @NotNull String stage,
            int transaction,
            @NotNull String defaultReply)
            throws IOException {
        String scripted = script.reply(stage, transaction);
        if (DROP.equals(scripted)) {
            socket.close();
            return null;
        }
        if (HANG.equals(scripted)) {
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }
        String reply = scripted != null ? scripted : defaultReply;
        out.write(reply + "\r\n");
        out.flush();
        return reply;
    }

    /** The command verb only, so the record never holds a credential. */
    private static @NotNull String verb(@NotNull String line) {
        int space = line.indexOf(' ');
        return (space < 0 ? line : line.substring(0, space)).toUpperCase(Locale.ROOT);
    }

    private static @NotNull BufferedReader reader(@NotNull Socket socket) throws IOException {
        return new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    }

    private static @NotNull Writer writer(@NotNull OutputStream out) {
        return new OutputStreamWriter(out, StandardCharsets.UTF_8);
    }
}
