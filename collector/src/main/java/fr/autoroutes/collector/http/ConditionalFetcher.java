package fr.autoroutes.collector.http;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * GET conditionnel ({@code If-None-Match}, {@code If-Modified-Since}) avec compression et plafond d'octets : le QTV
 * passe de 1,4 Mo à 32 Ko en gzip et le serveur répond 304 quand rien n'a changé (inventaire, 1.1). Les validateurs
 * sont retenus par URL.
 */
public class ConditionalFetcher {

    static final long DEFAULT_MAX_RESPONSE_BYTES = 16L * 1024 * 1024;
    static final String USER_AGENT = "autoroutes-collector/0.1 (+https://github.com/SteelDevAndroid/autoroutes)";
    private static final Pattern HEADER_CHARSET = Pattern.compile("(?i)charset\\s*=\\s*\"?([^\\s;\"]+)\"?");
    private static final Pattern XML_ENCODING = Pattern.compile("<\\?xml[^>]*encoding=['\"]([^'\"]+)['\"]");

    private final HttpClient client;
    private final Duration readTimeout;
    private final long maxResponseBytes;
    private final Map<URI, Validators> validators = new ConcurrentHashMap<>();

    public ConditionalFetcher(Duration connectTimeout, Duration readTimeout) {
        this(connectTimeout, readTimeout, DEFAULT_MAX_RESPONSE_BYTES);
    }

    public ConditionalFetcher(Duration connectTimeout, Duration readTimeout, long maxResponseBytes) {
        this(HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NORMAL).build(),
                readTimeout, maxResponseBytes);
    }

    ConditionalFetcher(HttpClient client, Duration readTimeout) {
        this(client, readTimeout, DEFAULT_MAX_RESPONSE_BYTES);
    }

    ConditionalFetcher(HttpClient client, Duration readTimeout, long maxResponseBytes) {
        this.client = client;
        this.readTimeout = readTimeout;
        this.maxResponseBytes = maxResponseBytes;
    }

    /**
     * @param body         corps décodé selon l'en-tête HTTP ou le prologue XML (repli UTF-8), ou {@code null} si 304
     * @param lastModified en-tête {@code Last-Modified}, ou {@code null}
     */
    public record Response(URI uri, boolean notModified, String body, String lastModified, String etag) {
    }

    /** Lève {@link HttpStatusException} sur un statut autre que 200 ou 304, ou {@link IOException} si le flux dépasse le plafond. */
    public Response get(URI uri) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(readTimeout)
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", USER_AGENT)
                .GET();
        var known = validators.get(uri);
        if (known != null) {
            if (known.etag() != null) {
                request.header("If-None-Match", known.etag());
            }
            if (known.lastModified() != null) {
                request.header("If-Modified-Since", known.lastModified());
            }
        }
        var response = client.send(request.build(), info -> {
            if (info.statusCode() != 200) {
                return HttpResponse.BodySubscribers.replacing(new byte[0]);
            }
            return boundedSubscriber(maxResponseBytes);
        });
        if (response.statusCode() == 304) {
            return new Response(uri, true, null, known == null ? null : known.lastModified(),
                    known == null ? null : known.etag());
        }
        if (response.statusCode() != 200) {
            throw new HttpStatusException(uri, response.statusCode());
        }
        var etag = response.headers().firstValue("ETag").orElse(null);
        var lastModified = response.headers().firstValue("Last-Modified").orElse(null);
        var gzip = response.headers().firstValue("Content-Encoding").filter("gzip"::equalsIgnoreCase).isPresent();
        var rawBytes = response.body();
        var decodedBytes = gzip ? gunzipBounded(rawBytes, maxResponseBytes) : rawBytes;
        var charset = detectCharset(response.headers().firstValue("Content-Type"), decodedBytes);
        return new Response(uri, false, new String(decodedBytes, charset), lastModified, etag);
    }

    /** Borne la lecture HTTP bout-en-bout afin que {@code HttpRequest.timeout(readTimeout)} couvre tout le corps. */
    private static HttpResponse.BodySubscriber<byte[]> boundedSubscriber(long maxBytes) {
        return new HttpResponse.BodySubscriber<>() {
            private final CompletableFuture<byte[]> future = new CompletableFuture<>();
            private final ByteArrayOutputStream out = new ByteArrayOutputStream();
            private Flow.Subscription subscription;
            private long total;
            private boolean failed;

            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                this.subscription = subscription;
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(List<ByteBuffer> items) {
                if (failed) {
                    return;
                }
                for (var buf : items) {
                    int remaining = buf.remaining();
                    total += remaining;
                    if (total > maxBytes) {
                        failed = true;
                        subscription.cancel();
                        future.completeExceptionally(new IOException("Réponse trop volumineuse (> " + maxBytes + " octets)"));
                        return;
                    }
                    var chunk = new byte[remaining];
                    buf.get(chunk);
                    out.write(chunk, 0, remaining);
                }
            }

            @Override
            public void onError(Throwable throwable) {
                if (!failed) {
                    failed = true;
                    future.completeExceptionally(throwable);
                }
            }

            @Override
            public void onComplete() {
                if (!failed) {
                    future.complete(out.toByteArray());
                }
            }

            @Override
            public CompletionStage<byte[]> getBody() {
                return future;
            }
        };
    }

    /**
     * Les validateurs ne sont retenus qu'une fois le contenu traité : un document reçu puis perdu (panne Kafka) doit être
     * redemandé en entier au passage suivant, pas répondu 304.
     */
    public void commit(Response response) {
        if (!response.notModified() && (response.etag() != null || response.lastModified() != null)) {
            validators.put(response.uri(), new Validators(response.etag(), response.lastModified()));
        }
    }

    private static byte[] gunzipBounded(byte[] bytes, long maxBytes) throws IOException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            return readBounded(in, maxBytes);
        }
    }

    private static byte[] readBounded(InputStream in, long maxBytes) throws IOException {
        var buffer = new byte[8192];
        var out = new ByteArrayOutputStream();
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("Réponse trop volumineuse (> " + maxBytes + " octets)");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    static Charset detectCharset(Optional<String> contentType, byte[] bytes) {
        if (contentType.isPresent()) {
            var matcher = HEADER_CHARSET.matcher(contentType.get());
            if (matcher.find()) {
                return charsetOrUtf8(matcher.group(1));
            }
        }
        var prefix = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.ISO_8859_1);
        if (prefix.contains("<?xml")) {
            var matcher = XML_ENCODING.matcher(prefix);
            if (matcher.find()) {
                return charsetOrUtf8(matcher.group(1));
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static Charset charsetOrUtf8(String name) {
        try {
            return Charset.forName(name.strip());
        } catch (IllegalArgumentException e) {
            return StandardCharsets.UTF_8;
        }
    }

    private record Validators(String etag, String lastModified) {
    }

    public static final class HttpStatusException extends IOException {

        private final int status;

        public HttpStatusException(URI uri, int status) {
            super("HTTP " + status + " sur " + uri);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
