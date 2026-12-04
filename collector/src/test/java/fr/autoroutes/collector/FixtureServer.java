package fr.autoroutes.collector;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Serveur HTTP local qui rejoue des fixtures : les tests ne touchent jamais un flux externe. Gère {@code ETag} et
 * {@code If-None-Match} comme le serveur Bison Futé (304 constaté à l'inventaire).
 */
public final class FixtureServer implements AutoCloseable {

    public static final Path FIXTURES = Path.of("src/test/resources/datex2");

    private final HttpServer server;
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    public record Reply(int status, String body, String etag, String lastModified) {
    }

    public FixtureServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            var path = exchange.getRequestURI().getPath();
            requests.add(path);
            var reply = replies.get(path);
            if (reply == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            var ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
            if (reply.etag() != null) {
                exchange.getResponseHeaders().add("ETag", reply.etag());
            }
            if (reply.lastModified() != null) {
                exchange.getResponseHeaders().add("Last-Modified", reply.lastModified());
            }
            if (reply.etag() != null && reply.etag().equals(ifNoneMatch)) {
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            var bytes = reply.body() == null ? new byte[0] : reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    public URI base(String directory) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + directory);
    }

    public FixtureServer serve(String path, String body, String etag, String lastModified) {
        replies.put(path, new Reply(200, body, etag, lastModified));
        return this;
    }

    public FixtureServer fail(String path, int status) {
        replies.put(path, new Reply(status, "erreur", null, null));
        return this;
    }

    public List<String> requests() {
        return requests;
    }

    public static String fixture(String relative) {
        try {
            return Files.readString(FIXTURES.resolve(relative), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
