package home.quiet.tv;

import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/**
 * Guards NanoHTTPD listening sockets against accept() IOException spin loops and delays TLS
 * socket creation until a TCP connection is actually accepted.
 */
final class LocalServerSocketFactory implements NanoHTTPD.ServerSocketFactory {
    static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final long FAILURE_BACKOFF_MS = 50L;

    private final String tag;
    private final SSLSocketFactory tlsFactory;
    private final String[] protocols;
    private final Runnable onBroken;

    private LocalServerSocketFactory(String tag, SSLSocketFactory tlsFactory, String[] protocols, Runnable onBroken) {
        this.tag = tag;
        this.tlsFactory = tlsFactory;
        this.protocols = protocols == null ? null : protocols.clone();
        this.onBroken = onBroken;
    }

    static LocalServerSocketFactory plain(String tag, Runnable onBroken) {
        return new LocalServerSocketFactory(tag, null, null, onBroken);
    }

    static LocalServerSocketFactory tls(String tag, SSLSocketFactory tlsFactory, String[] protocols, Runnable onBroken) {
        return new LocalServerSocketFactory(tag, tlsFactory, protocols, onBroken);
    }

    @Override
    public ServerSocket create() throws IOException {
        return new GuardedServerSocket(tag, tlsFactory, protocols, onBroken);
    }

    static class GuardedServerSocket extends ServerSocket {
        private final String tag;
        private final SSLSocketFactory tlsFactory;
        private final String[] protocols;
        private final Runnable onBroken;
        private final AtomicBoolean brokenNotified = new AtomicBoolean(false);
        private int consecutiveFailures;

        GuardedServerSocket(String tag, SSLSocketFactory tlsFactory, String[] protocols, Runnable onBroken) throws IOException {
            super();
            this.tag = tag;
            this.tlsFactory = tlsFactory;
            this.protocols = protocols;
            this.onBroken = onBroken;
        }

        Socket acceptRaw() throws IOException {
            return super.accept();
        }

        void backoff() {
            try {
                Thread.sleep(FAILURE_BACKOFF_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public Socket accept() throws IOException {
            Socket accepted;
            try {
                accepted = acceptRaw();
            } catch (SocketTimeoutException timeout) {
                throw timeout;
            } catch (IOException error) {
                if (isClosed()) throw error;
                int failures = ++consecutiveFailures;
                if (failures >= MAX_CONSECUTIVE_FAILURES) {
                    closeQuietly(this);
                    if (brokenNotified.compareAndSet(false, true)) {
                        DiagnosticLog.info("local.server.accept_broken",
                            "tag=" + tag + " failures=" + failures + " error=" + error.getClass().getSimpleName());
                        if (onBroken != null) {
                            try { onBroken.run(); } catch (RuntimeException ignored) {}
                        }
                    }
                } else {
                    backoff();
                }
                throw error;
            }
            consecutiveFailures = 0;
            if (tlsFactory == null) return accepted;
            return wrapTls(accepted);
        }

        private Socket wrapTls(Socket accepted) throws IOException {
            try {
                String peer = accepted.getInetAddress() == null ? null : accepted.getInetAddress().getHostAddress();
                SSLSocket tls = (SSLSocket) tlsFactory.createSocket(accepted, peer, accepted.getPort(), true);
                tls.setUseClientMode(false);
                tls.setWantClientAuth(false);
                tls.setNeedClientAuth(false);
                if (protocols != null) tls.setEnabledProtocols(protocols);
                return tls;
            } catch (IOException | RuntimeException error) {
                closeQuietly(accepted);
                throw error;
            }
        }

        private static void closeQuietly(Closeable closeable) {
            if (closeable == null) return;
            try { closeable.close(); } catch (IOException ignored) {}
        }
    }
}
