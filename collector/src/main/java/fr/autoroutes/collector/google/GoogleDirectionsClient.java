package fr.autoroutes.collector.google;

import fr.autoroutes.collector.google.GoogleDirectionsParser.RouteTraffic;
import fr.autoroutes.collector.google.GoogleDirectionsParser.UpstreamException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Client HTTP sans clé pour {@code /maps/preview/directions}, borné en taille et en durée de lecture.
 * Sur HTTP 403/429/503, redirection mur de consentement ou réponse HTML, signale {@code stopProbing=true} sans
 * jamais tenter de contourner un défi anti-bot.
 */
public class GoogleDirectionsClient {

    private static final Logger LOG = LoggerFactory.getLogger(GoogleDirectionsClient.class);

    static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36";
    static final String SEC_CH_UA = "\"Google Chrome\";v=\"159\", \"Not/A)Brand\";v=\"8\", \"Chromium\";v=\"159\"";

    private final HttpClient http;
    private final URI warmUrl;
    private final URI directionsUrl;
    private final Duration readTimeout;
    private final long maxResponseBytes;
    private final GoogleDirectionsParser parser;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private volatile boolean warmed;

    public GoogleDirectionsClient(URI warmUrl, URI directionsUrl, Duration connectTimeout, Duration readTimeout,
                                  long maxResponseBytes, JsonMapper json) {
        this.warmUrl = warmUrl;
        this.directionsUrl = directionsUrl;
        this.readTimeout = readTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.parser = new GoogleDirectionsParser(json);
        this.http = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.cookies.put("SOCS", "CAESHAgBEhIaAB");
        this.cookies.put("CONSENT", "YES+");
    }

    public List<RouteTraffic> fetch(double oLat, double oLng, double dLat, double dLng)
            throws IOException, InterruptedException {
        ensureWarmed();
        String pb = GoogleDirectionsPb.build(oLat, oLng, dLat, dLng);
        String sep = directionsUrl.getRawQuery() == null || directionsUrl.getRawQuery().isEmpty() ? "?" : "&";
        URI uri = URI.create(directionsUrl + sep + "pb=" + URLEncoder.encode(pb, StandardCharsets.UTF_8));
        var res = send(uri, false, readTimeout);
        if (res.statusCode() != 200) {
            boolean stop = res.statusCode() == 403 || res.statusCode() == 429 || res.statusCode() == 503;
            throw new UpstreamException("Directions HTTP " + res.statusCode(), stop);
        }
        String expectedHost = directionsUrl.getHost();
        String finalHost = res.uri().getHost();
        if (expectedHost != null && expectedHost.endsWith("google.com")
                && finalHost != null && !finalHost.endsWith("google.com")) {
            throw new UpstreamException("Redirigé vers " + finalHost + " (mur de consentement).", true);
        }
        String body = new String(res.body(), StandardCharsets.UTF_8);
        return parser.parse(body);
    }

    private void ensureWarmed() throws InterruptedException {
        if (warmed) {
            return;
        }
        synchronized (this) {
            if (warmed) {
                return;
            }
            try {
                var res = send(warmUrl, true, readTimeout);
                LOG.debug("Session Google Maps amorcée : HTTP {} ({} cookies)", res.statusCode(), cookies.size());
            } catch (IOException e) {
                LOG.warn("Amorçage de session Google Maps échoué ({}), poursuite de la requête directions", e.getMessage());
            }
            warmed = true;
        }
    }

    private HttpResponse<byte[]> send(URI uri, boolean document, Duration timeout)
            throws IOException, InterruptedException {
        var req = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-CH-UA", SEC_CH_UA)
                .header("Sec-CH-UA-Mobile", "?0")
                .header("Sec-CH-UA-Platform", "\"Windows\"")
                .header("Cookie", cookieHeader());
        if (document) {
            req.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "none");
        } else {
            req.header("Accept", "*/*")
                    .header("Referer", "https://www.google.com/maps/")
                    .header("Sec-Fetch-Dest", "empty")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Downlink", "10")
                    .header("RTT", "50");
        }
        try {
            var res = http.send(req.GET().build(), info -> boundedSubscriber(maxResponseBytes));
            absorbCookies(res.headers().allValues("set-cookie"));
            return res;
        } catch (HttpTimeoutException e) {
            throw new UpstreamException("Délai dépassé vers Google Maps.", false);
        }
    }

    private String cookieHeader() {
        synchronized (cookies) {
            var sb = new StringBuilder();
            for (var entry : cookies.entrySet()) {
                if (!sb.isEmpty()) {
                    sb.append("; ");
                }
                sb.append(entry.getKey()).append('=').append(entry.getValue());
            }
            return sb.toString();
        }
    }

    private void absorbCookies(List<String> setCookies) {
        synchronized (cookies) {
            for (String raw : setCookies) {
                int semi = raw.indexOf(';');
                String pair = semi < 0 ? raw : raw.substring(0, semi);
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                if (name.equalsIgnoreCase("CONSENT") && !value.startsWith("YES")) {
                    continue;
                }
                cookies.put(name, value);
            }
        }
    }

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
                        future.completeExceptionally(new IOException("Réponse Google trop volumineuse (> " + maxBytes + " octets)"));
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
}
