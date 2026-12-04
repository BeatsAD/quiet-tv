package home.quiet.tv;

import fi.iki.elonen.NanoHTTPD;
import java.io.IOException;
import java.net.*;
import java.util.Collections;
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

    /** Allows the advertised LAN host or another active LAN IPv4 on this device with matching Origin. */
    static boolean allowedRequest(String primaryHost, int port, String hostHeader, String originHeader) {
        if (hostHeader == null || hostHeader.isEmpty()) return false;
        boolean hostAllowed = primaryHost != null && (primaryHost + ":" + port).equalsIgnoreCase(hostHeader);
        if (!hostAllowed) {
            String suffix = ":" + port;
            if (!hostHeader.endsWith(suffix) || hostHeader.length() <= suffix.length()) return false;
            String requestHost = hostHeader.substring(0, hostHeader.length() - suffix.length());
            try {
                for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!nic.isUp() || nic.isLoopback()) continue;
                    for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                        if (WallpaperUploadPanel.usableLanAddress(address) && requestHost.equals(address.getHostAddress())) {
                            hostAllowed = true;
                            break;
                        }
                    }
                    if (hostAllowed) break;
                }
            } catch (SocketException ignored) {
                return false;
            }
        }
        if (!hostAllowed) return false;
        return originHeader == null || originHeader.equalsIgnoreCase("http://" + hostHeader);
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
                    try { close(); } catch (IOException ignored) {}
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
                try { accepted.close(); } catch (IOException ignored) {}
                throw error;
            }
        }
    }
}
