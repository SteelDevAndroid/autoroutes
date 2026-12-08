package fr.autoroutes.collector.google;

import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Construction du paramètre {@code pb} pour {@code /maps/preview/directions} (protocole Vela SPEC 3.4).
 * Le mode {@code !1e0} (voiture) est le seul qui porte le trafic en temps réel.
 */
public final class GoogleDirectionsPb {

    public static final String DEFAULT_TEMPLATE =
            "!1m4!3m2!3d{OLAT}!4d{OLNG}!6e2!1m4!3m2!3d{DLAT}!4d{DLNG}!6e2"
                    + "!3m12!1m3!1d24960.741896132306!2d-121.7527808!3d38.554674999999996!2m3!1f0.0!2f0.0!3f0.0"
                    + "!3m2!1i1024!2i768!4f13.1!6m56!1m5!18b1!30b1!31m1!1b1!34e1!2m4!5m1!6e2!20e3!39b1!6m27!32i1"
                    + "!49b1!63m0!66b1!85b1!114b1!149b1!206b1!209b1!212b1!216b1!222b1!223b1!232b1!234b1!235b1"
                    + "!244b1!246b1!250b1!253b1!260b1!266b1!270b1!273b1!279b1!281b1!291m0!10b1!12b1!13b1!14b1"
                    + "!16b1!17m1!3e1!20m5!1e{MODE}!2e3!5e2!6b1!14b1!46m1!1b0!96b1!99b1!15i10142!20m28!1m6!1m2"
                    + "!1i0!2i0!2m2!1i530!2i768!1m6!1m2!1i974!2i0!2m2!1i1024!2i768!1m6!1m2!1i0!2i0!2m2!1i1024"
                    + "!2i20!1m6!1m2!1i0!2i748!2m2!1i1024!2i768!27b1!40i783!47m2!8b1!10e2";

    private static final Pattern DIRECTIONS_VIEW =
            Pattern.compile("(!3m12!1m3!1d)[0-9.]+(!2d)-?[0-9.]+(!3d)-?[0-9.]+");

    private GoogleDirectionsPb() {
    }

    public static String build(double oLat, double oLng, double dLat, double dLng) {
        double jitter = 1.0 + (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.004;
        return build(oLat, oLng, dLat, dLng, jitter);
    }

    static String build(double oLat, double oLng, double dLat, double dLng, double jitterFactor) {
        String fitted = fitDirections(DEFAULT_TEMPLATE, oLat, oLng, dLat, dLng, jitterFactor);
        return fitted
                .replace("{OLAT}", Double.toString(oLat))
                .replace("{OLNG}", Double.toString(oLng))
                .replace("{DLAT}", Double.toString(dLat))
                .replace("{DLNG}", Double.toString(dLng))
                .replace("{MODE}", "0");
    }

    static String fitDirections(String pb, double oLat, double oLng, double dLat, double dLng, double jitterFactor) {
        Matcher m = DIRECTIONS_VIEW.matcher(pb);
        if (!m.find()) {
            return pb;
        }
        double south = Math.min(oLat, dLat);
        double north = Math.max(oLat, dLat);
        double west = Math.min(oLng, dLng);
        double east = Math.max(oLng, dLng);
        double lat = (south + north) / 2.0;
        double lng = (west + east) / 2.0;
        double spanM = Math.max(
                (north - south) * 111_320.0,
                (east - west) * 111_320.0 * Math.cos(Math.toRadians(lat)));
        double meters = Math.max(spanM * 1.35, 1_500.0);
        String d = Double.toString(meters * jitterFactor);
        return pb.substring(0, m.start()) + m.group(1) + d + m.group(2) + lng + m.group(3) + lat + pb.substring(m.end());
    }
}
