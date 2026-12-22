package org.kekrop.it.mail;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.NotNull;

/**
 * The relay address of the outage scenario (MAIL-E2E-DELIVERY-4): a loopback port that is reserved at
 * construction but has nothing listening on it, so the application finds its relay unreachable when it
 * starts. {@link #open} later starts a plain byte relay on exactly that port towards the real Mailpit, which
 * is the moment the relay becomes reachable, while the application keeps the same {@code mail.smtp.host} and
 * {@code mail.smtp.port} and is never restarted. A real SMTP conversation still happens with the real Mailpit:
 * the relay copies bytes and knows no protocol.
 */
final class LateRelay implements AutoCloseable {

    static final @NotNull String HOST = "127.0.0.1";

    private final int port;
    private final Set<Socket> live = ConcurrentHashMap.newKeySet();
    private volatile ServerSocket server;

    LateRelay() {
        // Bind to an ephemeral port to learn a free one, then release it: nothing listens until open().
        try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getByName(HOST))) {
            this.port = probe.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("No free loopback port could be reserved.", e);
        }
    }

    int port() {
        return port;
    }

    /** Starts accepting on the reserved port and relaying every connection to {@code targetHost:targetPort}. */
    void open(@NotNull String targetHost, int targetPort) {
        try {
            ServerSocket listening = new ServerSocket(port, 50, InetAddress.getByName(HOST));
            server = listening;
            Thread.ofVirtual().name("late-relay-accept").start(() -> acceptLoop(listening, targetHost, targetPort));
        } catch (IOException e) {
            throw new IllegalStateException("The reserved port " + port + " could not be bound.", e);
        }
    }

    private void acceptLoop(@NotNull ServerSocket listening, @NotNull String targetHost, int targetPort) {
        while (!listening.isClosed()) {
            try {
                Socket client = listening.accept();
                Socket upstream;
                try {
                    upstream = new Socket(targetHost, targetPort);
                } catch (IOException e) {
                    // Close the accepted client at once, so it fails fast instead of hanging on a half-open
                    // socket that close() could never reach.
                    closeQuietly(client);
                    continue;
                }
                live.add(client);
                live.add(upstream);
                Thread.ofVirtual().start(() -> copy(client, upstream));
                Thread.ofVirtual().start(() -> copy(upstream, client));
            } catch (IOException e) {
                // Closed listener ends the loop; a failed upstream connect just drops that one client.
            }
        }
    }

    private void copy(@NotNull Socket from, @NotNull Socket to) {
        try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException e) {
            // Either side closing ends the copy.
        } finally {
            closeQuietly(from);
            closeQuietly(to);
        }
    }

    private void closeQuietly(@NotNull Socket socket) {
        live.remove(socket);
        try {
            socket.close();
        } catch (IOException e) {
            // Nothing left to release.
        }
    }

    @Override
    public void close() {
        ServerSocket listening = server;
        if (listening != null) {
            try {
                listening.close();
            } catch (IOException e) {
                // Already closed.
            }
        }
        for (Socket socket : live) {
            closeQuietly(socket);
        }
    }
}
