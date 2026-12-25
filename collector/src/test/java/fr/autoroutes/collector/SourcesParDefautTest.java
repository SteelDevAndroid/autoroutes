package fr.autoroutes.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * Les dossiers Traficolor portent le préfixe de leurs fichiers ({@code TraficLyon/TraficLyon_DataTRT_*.xml}) : l'URL par
 * défaut a visé {@code Lyon/}, qui répond 404, sans qu'aucun test sur serveur simulé ne le voie.
 */
class SourcesParDefautTest {

    private static final String DOSSIER = "/publicationsDIR/TRAFICOLOR-DIR/TraficLyon/";

    @Test
    void urlTraficolorDuCode() {
        var proprietes = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("collector", CollectorProperties.class);
        assertThat(proprietes.sources().dirTraficolor().baseUrl().getPath()).endsWith(DOSSIER);
    }

    @Test
    void urlTraficolorDeApplicationYaml() throws Exception {
        var environnement = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
                .forEach(environnement.getPropertySources()::addLast);
        assertThat(environnement.getProperty("collector.sources.dir-traficolor.base-url")).endsWith(DOSSIER);
    }
}
