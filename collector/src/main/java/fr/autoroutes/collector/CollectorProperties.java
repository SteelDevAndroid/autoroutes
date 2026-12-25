package fr.autoroutes.collector;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration du collecteur. Les noms de topics prennent tous le préfixe : le cluster Kafka est partagé avec
 * Kafka SQL Explorer (ADR 0001, préfixe {@code tra.} décidé au point d'arrêt 2).
 *
 * @param provenance valeur de l'en-tête {@code x-provenance} : {@code observed} pour les flux réels
 * @param tick       pas de l'ordonnanceur ; chaque source a ensuite son propre intervalle
 */
@ConfigurationProperties("collector")
public record CollectorProperties(
        @DefaultValue("tra.") String topicPrefix,
        @DefaultValue("observed") String provenance,
        @DefaultValue("10s") Duration tick,
        @DefaultValue("60s") Duration ackTimeout,
        @DefaultValue Http http,
        @DefaultValue Failure failure,
        @DefaultValue Sources sources) {

    public record Http(@DefaultValue("10s") Duration connectTimeout,
                       @DefaultValue("60s") Duration readTimeout,
                       @DefaultValue("16777216") long maxResponseBytes) {
    }

    /**
     * Nouvelle tentative à {@code initialBackoff}, doublée à chaque échec jusqu'à {@code maxBackoff} ; après
     * {@code maxConsecutive} échecs, la source est suspendue {@code suspension}, puis réessayée.
     */
    public record Failure(@DefaultValue("30s") Duration initialBackoff, @DefaultValue("6m") Duration maxBackoff,
                          @DefaultValue("5") int maxConsecutive, @DefaultValue("15m") Duration suspension) {
    }

    public record Sources(@DefaultValue DirQtv dirQtv,
                          @DefaultValue DirEvents dirEvents,
                          @DefaultValue DirEventsDirif dirEventsDirif,
                          @DefaultValue DirTraficolor dirTraficolor,
                          @DefaultValue GoogleDirections googleDirections) {
    }

    /**
     * @param checkInterval intervalle de lecture de {@code date.txt} (24 octets) ; le document n'est téléchargé que
     *                      s'il a changé, donc au plus une fois par période de publication (6 min)
     * @param staleAfter    durée sans donnée neuve ou âge maximal d'observation avant statut {@code STALE}
     */
    public record DirQtv(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/") URI baseUrl,
            @DefaultValue("60s") Duration checkInterval,
            @DefaultValue("30m") Duration staleAfter) {
    }

    /**
     * @param snapshotInterval   relecture de l'agrégat {@code content.xml}, publié toutes les heures, pour retirer les
     *                           situations closes
     * @param maxFilesPerPass    fichiers unitaires lus au plus par passage ; au-delà, reprise par l'agrégat
     * @param startupBackfill    fichiers unitaires relus au démarrage, après l'agrégat, pour couvrir l'heure écoulée
     * @param staleAfter         durée sans donnée neuve avant statut {@code STALE}
     */
    public record DirEvents(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/") URI baseUrl,
            @DefaultValue("60s") Duration checkInterval,
            @DefaultValue("1h") Duration snapshotInterval,
            @DefaultValue("120") int maxFilesPerPass,
            @DefaultValue("90") int startupBackfill,
            @DefaultValue("2h") Duration staleAfter) {
    }

    /**
     * Événementiel DIR Île-de-France (désactivé par défaut).
     */
    public record DirEventsDirif(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/DIRIF/") URI baseUrl,
            @DefaultValue("60s") Duration checkInterval,
            @DefaultValue("1h") Duration snapshotInterval,
            @DefaultValue("120") int maxFilesPerPass,
            @DefaultValue("90") int startupBackfill,
            @DefaultValue("2h") Duration staleAfter) {
    }

    /**
     * Traficolor DIR : états de trafic par agglomération (Lyon par défaut, désactivé par défaut).
     *
     * @param period période nominale des états publiés, utilisée lors de la normalisation
     */
    public record DirTraficolor(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/TRAFICOLOR-DIR/TraficLyon/") URI baseUrl,
            @DefaultValue("60s") Duration checkInterval,
            @DefaultValue("60s") Duration period,
            @DefaultValue("30m") Duration staleAfter) {
    }

    /**
     * Source expérimentale Google Maps ({@code /maps/preview/directions}, réseau concédé), désactivée par défaut.
     *
     * @param requestDelay délai de courtoisie entre deux corridors consécutifs
     */
    public record GoogleDirections(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("https://www.google.com/maps?hl=en&gl=us") URI warmUrl,
            @DefaultValue("https://www.google.com/maps/preview/directions?authuser=0&hl=en&gl=us") URI directionsUrl,
            @DefaultValue("5m") Duration checkInterval,
            @DefaultValue("1500ms") Duration requestDelay,
            @DefaultValue("30m") Duration staleAfter) {
    }
}
