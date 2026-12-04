package fr.autoroutes.collector.geo;

import fr.autoroutes.collector.model.MeasurementSite.Position;

/**
 * Lambert-93 (EPSG:2154) vers latitude/longitude RGF93, par la projection conique conforme inverse de l'IGN
 * (note NTG_71, algorithmes ALG0004 et ALG0001). RGF93 et WGS84 diffèrent de moins d'un mètre, bien en deçà de la
 * précision d'un PR : pas de bibliothèque de projection pour quelques centaines de points.
 */
public final class Lambert93 {

    private static final double N = 0.7256077650532670;
    private static final double C = 11_754_255.4261;
    private static final double XS = 700_000.0;
    private static final double YS = 12_655_612.0499;
    private static final double LAMBDA0 = Math.toRadians(3.0);
    private static final double E = 0.0818191910428158;
    private static final double EPSILON = 1e-11;

    private Lambert93() {
    }

    public static Position toWgs84(double x, double y) {
        var dx = x - XS;
        var dy = YS - y;
        var r = Math.hypot(dx, dy);
        var gamma = Math.atan2(dx, dy);
        var longitude = LAMBDA0 + gamma / N;
        var isometricLatitude = -Math.log(r / C) / N;
        var latitude = 2 * Math.atan(Math.exp(isometricLatitude)) - Math.PI / 2;
        for (var i = 0; i < 20; i++) {
            var sin = E * Math.sin(latitude);
            var next = 2 * Math.atan(Math.pow((1 + sin) / (1 - sin), E / 2) * Math.exp(isometricLatitude)) - Math.PI / 2;
            if (Math.abs(next - latitude) < EPSILON) {
                latitude = next;
                break;
            }
            latitude = next;
        }
        return new Position(Math.toDegrees(latitude), Math.toDegrees(longitude));
    }
}
