package fr.autoroutes.collector.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.autoroutes.collector.FixtureServer;
import java.time.Duration;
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
}
