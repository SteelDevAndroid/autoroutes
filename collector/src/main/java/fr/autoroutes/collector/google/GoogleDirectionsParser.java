package fr.autoroutes.collector.google;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parseur du flux positionnel {@code /maps/preview/directions} (Vela SPEC 3.4) basé sur Jackson.
 * Distingue explicitement un blocage amont ({@link UpstreamException}) d'une dérive de schéma
 * ({@link CalibrationNeededException}).
 */
public final class GoogleDirectionsParser {

    static final double MAX_PLAUSIBLE_SPEED_KMH = 250.0;

    private static final String[] XSSI_GUARDS = {
            ")]}'\n",
            ")]}',\n",
            ")]}'\r\n",
            ")]}'",
            ")]}",
            "while(1);",
            "for(;;);"
    };

    private final JsonMapper json;

    public GoogleDirectionsParser(JsonMapper json) {
        this.json = json;
    }

    public List<RouteTraffic> parse(String body) throws UpstreamException {
        if (body == null || body.isBlank()) {
            throw new CalibrationNeededException("réponse directions vide");
        }
        String head = body.stripLeading();
        if (head.startsWith("<") || head.regionMatches(true, 0, "<!DOCTYPE", 0, 9)) {
            throw new UpstreamException("Google a renvoyé du HTML, pas le flux directions.", true);
        }
        JsonNode root;
        try {
            root = json.readTree(stripGuard(body));
        } catch (JacksonException e) {
            throw new CalibrationNeededException("directions JSON illisible : " + e.getMessage());
        }
        JsonNode routes = at(root, 0, 1);
        if (routes == null || !routes.isArray()) {
            throw new CalibrationNeededException("directions routes absentes (root[0][1])");
        }
        JsonNode geoms = at(root, 0, 7);
        var out = new ArrayList<RouteTraffic>();
        for (int i = 0; i < routes.size(); i++) {
            JsonNode geom = geoms != null && geoms.isArray() && i < geoms.size() ? geoms.get(i) : null;
            var parsed = parseRoute(routes.get(i), geom);
            if (parsed != null) {
                out.add(parsed);
            }
        }
        if (out.isEmpty()) {
            throw new CalibrationNeededException("directions : 0 itinéraire extrait");
        }
        return List.copyOf(out);
    }

    static String stripGuard(String body) {
        String s = body.startsWith("\uFEFF") ? body.substring(1) : body;
        for (String guard : XSSI_GUARDS) {
            if (s.startsWith(guard)) {
                return s.substring(guard.length()).stripLeading();
            }
        }
        return s;
    }

    private static RouteTraffic parseRoute(JsonNode route, JsonNode geometry) {
        JsonNode summary = at(route, 0);
        if (summary == null || !summary.isArray()) {
            return null;
        }
        Double distance = asDouble(at(summary, 2, 0));
        Double typical = asDouble(at(summary, 3, 0));
        if (distance == null || typical == null) {
            return null;
        }
        Double traffic = asDouble(at(summary, 10, 0, 0));
        Double low = asDouble(at(summary, 10, 4, 0));
        Double high = asDouble(at(summary, 10, 4, 1));
        String text = asText(at(summary, 1));
        return new RouteTraffic(text, distance, typical, traffic, low, high, spans(route), polyline(geometry));
    }

    private static List<Span> spans(JsonNode route) {
        JsonNode arr = at(route, 3, 5, 0);
        if (arr == null || !arr.isArray()) {
            return List.of();
        }
        var out = new ArrayList<Span>();
        for (JsonNode item : arr) {
            Integer level = asInt(at(item, 0));
            Double start = asDouble(at(item, 1));
            Double len = asDouble(at(item, 2));
            if (level == null || start == null || len == null || len <= 0.0 || level < 1) {
                continue;
            }
            out.add(new Span(level, start, len));
        }
        out.sort(Comparator.comparingDouble(Span::startMeters));
        return List.copyOf(out);
    }

    private static List<Point> polyline(JsonNode node) {
        JsonNode lats = at(node, 0);
        JsonNode lngs = at(node, 1);
        if (lats == null || lngs == null || !lats.isArray() || !lngs.isArray()
                || lats.size() != lngs.size() || lats.size() < 2) {
            return List.of();
        }
        long la = 0;
        long ln = 0;
        var out = new ArrayList<Point>(lats.size());
        for (int i = 0; i < lats.size(); i++) {
            Long dLat = asLong(lats.get(i));
            Long dLng = asLong(lngs.get(i));
            if (dLat == null || dLng == null) {
                return List.of();
            }
            la += dLat;
            ln += dLng;
            out.add(new Point(la / 1e7, ln / 1e7));
        }
        return List.copyOf(out);
    }

    private static JsonNode at(JsonNode node, int... path) {
        JsonNode cur = node;
        for (int idx : path) {
            if (cur == null || !cur.isArray() || idx < 0 || idx >= cur.size()) {
                return null;
            }
            cur = cur.get(idx);
        }
        return cur;
    }

    private static Double asDouble(JsonNode node) {
        if (node == null || node.isNull() || node.isBoolean()) {
            return null;
        }
        if (node.isNumber()) {
            double v = node.asDouble();
            return Double.isFinite(v) ? v : null;
        }
        if (node.isString()) {
            try {
                double v = Double.parseDouble(node.asString().strip());
                return Double.isFinite(v) ? v : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Integer asInt(JsonNode node) {
        Double v = asDouble(node);
        return v == null ? null : (int) Math.rint(v);
    }

    private static Long asLong(JsonNode node) {
        if (node == null || node.isNull() || node.isBoolean()) {
            return null;
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        Double v = asDouble(node);
        return v == null ? null : Math.round(v);
    }

    private static String asText(JsonNode node) {
        return node != null && node.isString() ? node.asString() : null;
    }

    public record Point(double lat, double lng) {
    }

    public record Span(int level, double startMeters, double lengthMeters) {
        public String grade() {
            return switch (level) {
                case 1 -> "moderate";
                case 2 -> "heavy";
                default -> "severe";
            };
        }
    }

    public record RouteTraffic(
            String summary,
            double distanceMeters,
            double typicalSeconds,
            Double trafficSeconds,
            Double typicalLowSeconds,
            Double typicalHighSeconds,
            List<Span> spans,
            List<Point> polyline) {

        public boolean live() {
            return trafficSeconds != null && trafficSeconds > 0.0;
        }

        public Double trafficFactor() {
            if (!live() || typicalSeconds <= 0.0) {
                return null;
            }
            return trafficSeconds / typicalSeconds;
        }

        public Double factorClamped() {
            Double raw = trafficFactor();
            if (raw == null) {
                return null;
            }
            return Math.max(0.5, Math.min(4.0, raw));
        }

        /** Vitesse moyenne estimée en trafic live (km/h), arrondie au dixième ; {@code null} si absente ou non plausible. */
        public Double speedKmh() {
            if (!live() || distanceMeters <= 0.0) {
                return null;
            }
            double kmh = (distanceMeters / trafficSeconds) * 3.6;
            if (!Double.isFinite(kmh) || kmh <= 0.0 || kmh > MAX_PLAUSIBLE_SPEED_KMH) {
                return null;
            }
            return Math.round(kmh * 10.0) / 10.0;
        }

        /** Projection vers le vocabulaire Traficolor/Autoroutes ({@code freeFlow}/{@code heavy}/{@code congested}/{@code impossible}/{@code unknown}). */
        public String trafficStatus() {
            if (!live()) {
                return "unknown";
            }
            int maxLevel = spans.stream().mapToInt(Span::level).max().orElse(0);
            Double factor = trafficFactor();
            double f = factor == null ? 1.0 : factor;
            if (maxLevel >= 3 || f >= 1.8) {
                return "impossible";
            }
            if (maxLevel == 2 || f >= 1.35) {
                return "congested";
            }
            if (maxLevel == 1 || f >= 1.12) {
                return "heavy";
            }
            return "freeFlow";
        }
    }

    public static final class CalibrationNeededException extends RuntimeException {
        public CalibrationNeededException(String message) {
            super(message);
        }
    }

    public static final class UpstreamException extends IOException {
        private final boolean stopProbing;

        public UpstreamException(String message, boolean stopProbing) {
            super(message);
            this.stopProbing = stopProbing;
        }

        public boolean stopProbing() {
            return stopProbing;
        }
    }
}
