package fr.autoroutes.collector.google;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Essai manuel contre le flux réel Google Maps (exclu de la CI par {@code @Tag("reseau")}).
 * Lancer avec : {@code mvn test -Dgroups=reseau -DexcludedGroups= -Dtest=EssaiGoogleDirectionsReelTest}.
 */
@Tag("reseau")
class EssaiGoogleDirectionsReelTest {

    @Test
    void sondeUnCorridorConcedeReel() throws Exception {
        var client = new GoogleDirectionsClient(
                URI.create("https://www.google.com/maps?hl=en&gl=us"),
                URI.create("https://www.google.com/maps/preview/directions?authuser=0&hl=en&gl=us"),
                Duration.ofSeconds(12),
                Duration.ofSeconds(25),
                16_777_216L,
                JsonMapper.builder().build());
        var corridor = GoogleCorridor.DEFAULT_CORRIDORS.getFirst();
        var routes = client.fetch(corridor.originLat(), corridor.originLng(), corridor.destLat(), corridor.destLng());
        assertThat(routes).isNotEmpty();
        var primary = routes.getFirst();
        assertThat(primary.distanceMeters()).isGreaterThan(50_000.0);
        assertThat(primary.live()).isTrue();
        assertThat(primary.speedKmh()).isNotNull().isBetween(10.0, 150.0);
    }
}
