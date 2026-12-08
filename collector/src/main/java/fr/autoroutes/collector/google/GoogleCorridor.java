package fr.autoroutes.collector.google;

import fr.autoroutes.collector.model.MeasurementSite;
import java.util.List;

/**
 * Corridor autoroutier concédé (gare de péage origine → destination) utilisé par le connecteur expérimental
 * {@code google-directions}. Coordonnées issues de {@code referentiel/gares-logiques-proposition.csv}.
 */
public record GoogleCorridor(
        String id,
        String roadRef,
        String operator,
        String originName,
        double originLat,
        double originLng,
        String destName,
        double destLat,
        double destLng) {

    /** Sept grands corridors concédés (non couverts par QTV-DIR). */
    public static final List<GoogleCorridor> DEFAULT_CORRIDORS = List.of(
            new GoogleCorridor("A1-chamant-fresnes", "A1", "SANEF",
                    "Chamant", 49.21558, 2.62803, "Fresnes", 50.32466, 2.91109),
            new GoogleCorridor("A4-coutevroult-montreuil", "A4", "SANEF",
                    "Coutevroult", 48.85356, 2.83862, "Montreuil", 49.00953, 3.14568),
            new GoogleCorridor("A6-fleury-pouilly", "A6", "APRR",
                    "Fleury-en-Bière", 48.42868, 2.53899, "Pouilly-en-Auxois", 47.32415, 4.48766),
            new GoogleCorridor("A7-vienne-lancon", "A7", "ASF",
                    "Vienne", 45.47580, 4.83257, "Lançon", 43.59404, 5.17263),
            new GoogleCorridor("A8-labarque-antibes", "A8", "ESCOTA",
                    "La Barque", 43.48329, 5.53837, "Antibes Nord", 43.60461, 7.06642),
            new GoogleCorridor("A10-starnoult-monnaie", "A10", "COFIROUTE",
                    "Saint-Arnoult", 48.54645, 1.91114, "Monnaie", 47.49158, 0.82452),
            new GoogleCorridor("A13-buchelay-heudebouville", "A13", "SAPN",
                    "Buchelay", 48.98384, 1.68125, "Heudebouville", 49.19135, 1.23288)
    );

    public MeasurementSite.Position midpoint() {
        return new MeasurementSite.Position((originLat + destLat) / 2.0, (originLng + destLng) / 2.0);
    }

    public int approxLengthMeters() {
        double r = 6_371_000.0;
        double p1 = Math.toRadians(originLat);
        double p2 = Math.toRadians(destLat);
        double dp = Math.toRadians(destLat - originLat);
        double dl = Math.toRadians(destLng - originLng);
        double s = Math.sin(dp / 2.0) * Math.sin(dp / 2.0)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2.0) * Math.sin(dl / 2.0);
        return (int) Math.round(2.0 * r * Math.asin(Math.min(1.0, Math.sqrt(s))));
    }

    public String directionLabel() {
        return originName + " -> " + destName;
    }
}
