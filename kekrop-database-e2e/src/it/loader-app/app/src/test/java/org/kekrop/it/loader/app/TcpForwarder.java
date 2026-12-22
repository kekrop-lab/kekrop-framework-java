package org.kekrop.it.loader.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.NotNull;

/**
 * A minimal, in-test plain-socket TCP relay (scenario): the real PostgreSQL of the {@code database-e2e} CI job is a GitLab CI service and cannot be
 * paused or stopped from a test, so this sandbox instead connects to it THROUGH this forwarder — closing
 * it (listener plus every live relayed socket, both directions) is this test's own way of making the
 * database genuinely unreachable, and re-opening it on the SAME bound port is this test's own way of
 * making it reachable again, without the app's own {@code KekropDatabaseConfig.url} ever changing.
 *
 * <p><b>Not a general-purpose proxy.</b> No TLS awareness, no protocol inspection, no backpressure
 * tuning — it copies bytes in both directions between an accepted client socket and a freshly opened
 * socket to the real target, on daemon threads, until either side closes or {@link #stop} is called.
 */
final class TcpForwarder implements AutoCloseable {

    private final @NotNull String targetHost;
    private final int targetPort;
    private final int boundPort;
    private final @NotNull Set<Socket> liveSockets = ConcurrentHashMap.newKeySet();

    private volatile @NotNull ServerSocket serverSocket;
    private volatile @NotNull Thread acceptThread;

    private TcpForwarder(@NotNull String targetHost, int targetPort, @NotNull ServerSocket serverSocket) {
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.boundPort = serverSocket.getLocalPort();
        this.serverSocket = serverSocket;
        this.acceptThread = beginAccepting();
    }

    /**
     * Binds an ephemeral local port and starts relaying every accepted connection to {@code
     * targetHost:targetPort}.
     *
     * @return the started forwarder, never {@code null} — {@link #port()} reads back the bound port
     */
    static @NotNull TcpForwarder start(@NotNull String targetHost, int targetPort) throws IOException {
        return new TcpForwarder(targetHost, targetPort, new ServerSocket(0));
    }

    /** The local port this forwarder listens on — fixed for its whole lifetime, across {@link #restart()}. */
    int port() {
        return boundPort;
    }

    /**
     * Stops accepting new connections and forcibly closes every currently-relayed socket, both directions
     * — the "database made unreachable" half of own scenario. Idempotent: calling this while
     * already stopped is a no-op.
     */
    void stop() throws IOException {
        ServerSocket server = serverSocket;
        if (server.isClosed()) {
            return;
        }
        server.close();
        for (Socket socket : liveSockets) {
            closeQuietly(socket);
        }
        liveSockets.clear();
    }

    /**
     * Re-binds the SAME {@link #port()} and resumes accepting — the "database reachable again" half.
     * Only valid after {@link #stop()}; the app's own {@code KekropDatabaseConfig.url} never has to
     * change, since it names this forwarder's port, not the real server's.
     */
    void restart() throws IOException {
        serverSocket = new ServerSocket(boundPort);
        acceptThread = beginAccepting();
    }

    @Override
    public void close() throws IOException {
        stop();
    }

    private @NotNull Thread beginAccepting() {
        Thread thread = new Thread(this::acceptLoop, "tcp-forwarder-accept-" + boundPort);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void acceptLoop() {
        ServerSocket server = serverSocket;
        while (!server.isClosed()) {
            Socket client;
            try {
                client = server.accept();
            } catch (IOException listenerClosed) {
                return;
            }
            relay(client);
        }
    }

    private void relay(@NotNull Socket client) {
        Socket upstream;
        try {
            upstream = new Socket(targetHost, targetPort);
        } catch (IOException upstreamUnreachable) {
            closeQuietly(client);
            return;
        }
        liveSockets.add(client);
        liveSockets.add(upstream);
        pipe(client, upstream);
        pipe(upstream, client);
    }

    private void pipe(@NotNull Socket from, @NotNull Socket to) {
        Thread thread = new Thread(() -> {
            try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
                in.transferTo(out);
            } catch (IOException oneSideClosed) {
                // Normal termination of this relay direction: the peer closed, or stop() aborted it.
            } finally {
                closeQuietly(from);
                closeQuietly(to);
            }
        }, "tcp-forwarder-pipe-" + boundPort);
        thread.setDaemon(true);
        thread.start();
    }

    private void closeQuietly(@NotNull Socket socket) {
        liveSockets.remove(socket);
        try {
            socket.close();
        } catch (SocketException alreadyClosed) {
            // Best-effort: the other pipe direction (or stop()) may already have closed this socket.
        } catch (IOException ignored) {
            // Best-effort teardown — nothing further to do if close() itself fails.
        }
    }
}
