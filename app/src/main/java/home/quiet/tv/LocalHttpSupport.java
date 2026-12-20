package home.quiet.tv;

import fi.iki.elonen.NanoHTTPD;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.security.SecureRandom;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Shared middleware helpers for all local NanoHTTPD servers: tokens, security headers,
 * strict bounded UTF-8 request body reading, gzip negotiation, rate limiting and thread bounds.
 */
final class LocalHttpSupport {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern QUALITY = Pattern.compile("(?i)q[ \\t]*=[ \\t]*(0(?:\\.[0-9]{0,3})?|1(?:\\.0{0,3})?)");

    /** Raised when a request body exceeds the caller's configured byte limit. */
    static class BodyTooLarge extends IOException {}

    interface ClosedCheck {
        boolean isClosed();
    }

    static String randomHexToken(int byteCount) {
        byte[] bytes = new byte[byteCount];
        RANDOM.nextBytes(bytes);
        return Hex.encode(bytes);
    }

    static String randomDigits(int digits) {
        StringBuilder out = new StringBuilder(digits);
        for (int i = 0; i < digits; i++) out.append((char) ('0' + RANDOM.nextInt(10)));
        return out.toString();
    }

    static boolean isJsonContentType(NanoHTTPD.IHTTPSession session) {
        String type = session.getHeaders().get("content-type");
        return type != null && type.toLowerCase(Locale.ROOT).split(";", 2)[0].trim().equals("application/json");
    }

    /**
     * Reads a fixed-length UTF-8 body up to {@code limit} bytes.
     * Rejects {@code Transfer-Encoding}, missing/non-positive {@code Content-Length},
     * oversized payloads ({@link BodyTooLarge}) and malformed UTF-8 byte sequences.
     */
    static String readUtf8Body(NanoHTTPD.IHTTPSession session, int limit) throws IOException {
        if (session.getHeaders().containsKey("transfer-encoding")) {
            throw new IOException("Unsupported transfer encoding");
        }
        int length;
        try {
            length = Integer.parseInt(session.getHeaders().get("content-length"));
        } catch (NumberFormatException error) {
            throw new IOException("Length required");
        }
        if (length > limit) throw new BodyTooLarge();
        if (length <= 0) throw new IOException("Empty body");
        byte[] bytes = new byte[length];
        try {
            new DataInputStream(session.getInputStream()).readFully(bytes);
            return Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (EOFException | CharacterCodingException error) {
            throw new IOException("Invalid UTF-8 body", error);
        }
    }

    static boolean acceptsGzip(NanoHTTPD.IHTTPSession session) {
        String encoding = session.getHeaders().get("accept-encoding");
        if (encoding == null) return false;
        double gzip = -1, wildcard = 0, identity = 0;
        for (String item : encoding.split(",")) {
            String[] parts = item.split(";", 2);
            String coding = parts[0].trim();
            double weight = 1;
            if (parts.length == 2) {
                Matcher quality = QUALITY.matcher(parts[1].trim());
                weight = quality.matches() ? Double.parseDouble(quality.group(1)) : 0;
            }
            if ("gzip".equalsIgnoreCase(coding) || "x-gzip".equalsIgnoreCase(coding)) {
                if (weight == 0) return false;
                gzip = weight;
            } else if ("*".equals(coding)) wildcard = weight;
            else if ("identity".equalsIgnoreCase(coding)) identity = weight;
        }
        // An explicit coding overrides "*" regardless of header order.
        if (gzip < 0) gzip = wildcard;
        return gzip > 0 && gzip >= identity;
    }

    /** Returns gzip-compressed bytes only when strictly smaller than {@code data}, else {@code null}. */
    static byte[] gzipIfSmaller(byte[] data) {
        if (data == null || data.length == 0) return null;
        try (ByteArrayOutputStream compressed = new ByteArrayOutputStream(data.length / 3 + 64);
             GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(data);
            gzip.finish();
            byte[] candidate = compressed.toByteArray();
            return candidate.length < data.length ? candidate : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    static NanoHTTPD.Response jsonBody(NanoHTTPD.Response.Status status, JSONObject value) {
        return NanoHTTPD.newFixedLengthResponse(status, "application/json; charset=utf-8", value.toString());
    }

    static NanoHTTPD.Response jsonBody(NanoHTTPD.Response.Status status, String key, Object value) {
        try {
            return jsonBody(status, new JSONObject().put(key, value));
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static NanoHTTPD.Response errorBody(NanoHTTPD.Response.Status status, String message) {
        return jsonBody(status, "message", message);
    }

    static NanoHTTPD.Response secureHeaders(NanoHTTPD.Response response, String csp, String cacheControl) {
        response.addHeader("Connection", "close");
        response.addHeader("Cache-Control", cacheControl);
        response.addHeader("Referrer-Policy", "no-referrer");
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Content-Security-Policy", csp);
        return response;
    }

    /** Overflow- and negative-nanoTime-safe failed-attempt rate limiter. */
    static final class AttemptLimiter {
        private final int maxAttempts;
        private final long blockNanos;
        private int failures;
        private boolean blocked;
        private long blockedUntil;

        AttemptLimiter(int maxAttempts, long blockNanos) {
            this.maxAttempts = maxAttempts;
            this.blockNanos = blockNanos;
        }

        boolean isBlocked(long now) {
            if (!blocked) return false;
            if (blockedUntil - now > 0) return true;
            blocked = false;
            return false;
        }

        boolean recordFailure(long now) {
            if (++failures < maxAttempts) return false;
            blockedUntil = now + blockNanos;
            blocked = true;
            failures = 0;
            return true;
        }

        void reset() {
            failures = 0;
            blocked = false;
        }
    }

    static NanoHTTPD.AsyncRunner boundedThreadRunner(int maxClients, String threadName, ClosedCheck closedCheck) {
        return new NanoHTTPD.AsyncRunner() {
            private final Set<NanoHTTPD.ClientHandler> clients = new HashSet<>();

            @Override public void exec(NanoHTTPD.ClientHandler client) {
                synchronized (clients) {
                    if (closedCheck.isClosed() || clients.size() >= maxClients) {
                        client.close();
                        return;
                    }
                    clients.add(client);
                }
                Thread thread = new Thread(client, threadName);
                thread.setDaemon(true);
                thread.start();
            }

            @Override public void closed(NanoHTTPD.ClientHandler client) {
                synchronized (clients) {
                    clients.remove(client);
                }
            }

            @Override public void closeAll() {
                synchronized (clients) {
                    for (NanoHTTPD.ClientHandler client : new ArrayList<>(clients)) client.close();
                    clients.clear();
                }
            }
        };
    }

    private LocalHttpSupport() {}
}
