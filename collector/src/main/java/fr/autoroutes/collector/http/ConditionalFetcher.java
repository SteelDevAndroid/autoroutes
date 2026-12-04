package fr.autoroutes.collector.http;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/**
 * GET conditionnel ({@code If-None-Match}, {@code If-Modified-Since}) avec compression : le QTV passe de 1,4 Mo à
 * 32 Ko en gzip et le serveur répond 304 quand rien n'a changé (inventaire, 1.1). Les validateurs sont retenus par URL.
 */
public class ConditionalFetcher {

    private final HttpClient client;
    private final Duration readTimeout;
    private final Map<URI, Validators> validators = new ConcurrentHashMap<>();

    public ConditionalFetcher(Duration connectTimeout, Duration readTimeout) {
        this(HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NORMAL).build(),
                readTimeout);
    }

    ConditionalFetcher(HttpClient client, Duration readTimeout) {
        this.client = client;
        this.readTimeout = readTimeout;
    }

    /**
     * @param body         corps décodé en UTF-8, ou {@code null} si 304
     * @param lastModified en-tête {@code Last-Modified}, ou {@code null}
     */
    public record Response(URI uri, boolean notModified, String body, String lastModified, String etag) {
    }

    /** Lève {@link HttpStatusException} sur un statut autre que 200 ou 304. */
    public Response get(URI uri) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(readTimeout).header("Accept-Encoding", "gzip").GET();
        var known = validators.get(uri);
        if (known != null) {
            if (known.etag() != null) {
                request.header("If-None-Match", known.etag());
            }
            if (known.lastModified() != null) {
                request.header("If-Modified-Since", known.lastModified());
            }
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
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
        var body = new String(gzip ? gunzip(response.body()) : response.body(), StandardCharsets.UTF_8);
        return new Response(uri, false, body, lastModified, etag);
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

    private static byte[] gunzip(byte[] bytes) throws IOException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            return in.readAllBytes();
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
