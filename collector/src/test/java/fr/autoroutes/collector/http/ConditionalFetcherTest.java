package fr.autoroutes.collector.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import fr.autoroutes.collector.FixtureServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ConditionalFetcherTest {

    private final FixtureServer server = new FixtureServer().serve("/date.txt", "2026-12-04T13:11:46+0100", "\"e1\"",
            "Fri, 04 Dec 2026 12:11:48 GMT");
    private final ConditionalFetcher fetcher = new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5));

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void lesValidateursNeServentQuApresAccuseDeTraitement() throws Exception {
        var uri = server.base("/date.txt");
        var first = fetcher.get(uri);
        assertThat(first.notModified()).isFalse();
        assertThat(first.body()).isEqualTo("2026-12-04T13:11:46+0100");
        assertThat(first.lastModified()).isEqualTo("Fri, 04 Dec 2026 12:11:48 GMT");
        assertThat(fetcher.get(uri).notModified()).as("pas encore d'accusé").isFalse();

        fetcher.commit(first);

        assertThat(fetcher.get(uri).notModified()).isTrue();
    }

    @Test
    void unStatutDErreurLeveUneExceptionPortantLeStatut() {
        server.fail("/qtvDir.xml", 500);
        assertThatThrownBy(() -> fetcher.get(server.base("/qtvDir.xml")))
                .isInstanceOfSatisfying(ConditionalFetcher.HttpStatusException.class, e -> assertThat(e.status()).isEqualTo(500));
    }

    @Test
    void uneReponseDepassantLePlafondEstRejeteeYComprisApresDecompressionGzip() throws Exception {
        var raw = new byte[512];
        var gz = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(gz)) {
            out.write(new byte[512]);
        }
        var custom = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        custom.createContext("/raw", ex -> {
            ex.sendResponseHeaders(200, raw.length);
            ex.getResponseBody().write(raw);
            ex.close();
        });
        custom.createContext("/gz", ex -> {
            ex.getResponseHeaders().add("Content-Encoding", "gzip");
            var bytes = gz.toByteArray();
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        custom.start();
        try {
            var bounded = new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5), 200);
            assertThatThrownBy(() -> bounded.get(URI.create("http://127.0.0.1:" + custom.getAddress().getPort() + "/raw")))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("volumineuse");
            assertThatThrownBy(() -> bounded.get(URI.create("http://127.0.0.1:" + custom.getAddress().getPort() + "/gz")))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("volumineuse");
        } finally {
            custom.stop(0);
        }
    }

    @Test
    void detecteLeCharsetHttpOuXmlEtEnvoieUnUserAgent() throws Exception {
        var seenUa = new AtomicReference<String>();
        var custom = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        custom.createContext("/http-iso", ex -> {
            seenUa.set(ex.getRequestHeaders().getFirst("User-Agent"));
            ex.getResponseHeaders().add("Content-Type", "text/plain; charset=ISO-8859-1");
            var bytes = "Péage d'Orléans".getBytes(StandardCharsets.ISO_8859_1);
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        custom.createContext("/xml-iso", ex -> {
            var bytes = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><root>Événement</root>"
                    .getBytes(StandardCharsets.ISO_8859_1);
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        custom.start();
        try {
            var port = custom.getAddress().getPort();
            var r1 = fetcher.get(URI.create("http://127.0.0.1:" + port + "/http-iso"));
            assertThat(r1.body()).isEqualTo("Péage d'Orléans");
            assertThat(seenUa.get()).contains("autoroutes-collector");

            var r2 = fetcher.get(URI.create("http://127.0.0.1:" + port + "/xml-iso"));
            assertThat(r2.body()).contains("Événement");
        } finally {
            custom.stop(0);
        }
    }

    @Test
    void unCorpsBloqueApresLesEnTetesEstInterrompuParLeReadTimeout() throws Exception {
        var stall = new java.util.concurrent.CountDownLatch(1);
        var custom = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        custom.createContext("/slow-body", ex -> {
            ex.sendResponseHeaders(200, 1024);
            ex.getResponseBody().write("partial".getBytes(StandardCharsets.UTF_8));
            ex.getResponseBody().flush();
            try {
                stall.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        custom.start();
        try {
            var shortTimeout = new ConditionalFetcher(Duration.ofSeconds(1), Duration.ofMillis(250));
            assertThatThrownBy(() -> shortTimeout.get(
                    URI.create("http://127.0.0.1:" + custom.getAddress().getPort() + "/slow-body")))
                    .isInstanceOf(IOException.class);
        } finally {
            stall.countDown();
            custom.stop(0);
        }
    }
}
