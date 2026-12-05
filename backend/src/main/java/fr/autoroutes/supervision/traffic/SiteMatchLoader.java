package fr.autoroutes.supervision.traffic;

import fr.autoroutes.supervision.SupervisionProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Charge au démarrage la table hors ligne des rattachements station → tronçon OSM. */
@Component
class SiteMatchLoader {

    private static final Logger LOG = LoggerFactory.getLogger(SiteMatchLoader.class);

    private final SupervisionProperties properties;
    private final TrafficRepository repository;

    SiteMatchLoader(SupervisionProperties properties, TrafficRepository repository) {
        this.properties = properties;
        this.repository = repository;
    }

    @EventListener(ApplicationReadyEvent.class)
    void loadOnStartup() {
        var traffic = properties.traffic();
        if (!traffic.enabled() || traffic.matchesFile() == null || traffic.matchesFile().isBlank()) {
            return;
        }
        var path = Path.of(traffic.matchesFile());
        if (!Files.isRegularFile(path)) {
            LOG.warn("Fichier de rattachement trafic absent ({}) : la couverture des tronçons restera vide", path);
            return;
        }
        try {
            var matches = SiteMatchCsvParser.parse(Files.readAllLines(path, StandardCharsets.UTF_8), SiteMatchCsvParser.DEFAULT_SOURCE_ID);
            repository.upsertSiteMatches(matches);
            LOG.info("Rattachements trafic chargés : {} stations depuis {}", matches.size(), path);
        } catch (IOException | RuntimeException e) {
            LOG.error("Impossible de charger les rattachements trafic depuis {}", path, e);
        }
    }
}
