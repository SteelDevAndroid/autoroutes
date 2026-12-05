package fr.autoroutes.collector.datex;

import fr.autoroutes.collector.model.MeasurementSite.Position;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.xml.stream.XMLStreamException;

/**
 * Lecture des {@code SituationPublication} DATEX II 2.x (Événementiel DIR), agrégat comme fichiers unitaires. Les
 * valeurs sortent telles que publiées ; le classement en types et le rejet relèvent de la normalisation.
 */
public final class SituationParser {

    private static final Pattern SITUATION_ID = Pattern.compile("<(?:\\w+:)?situation\\s[^>]*\\bid=\"([^\"]+)\"");

    private SituationParser() {
    }

    /** Vérifie qu'une réponse 200 est bien une publication DATEX II {@code SituationPublication} (et non une page HTML). */
    public static boolean isValidPublication(String document) {
        return document != null && document.contains("SituationPublication");
    }

    public record Entry(String recordId, String xml, Situation situation, String failure) {
    }

    public record Situation(String id, int version, String severity, Instant versionTime, List<SituationRecord> records) {

        public boolean isClosed() {
            return !records.isEmpty() && records.stream().allMatch(SituationRecord::isClosed);
        }
    }

    /**
     * @param locationType {@code Point} ou {@code Linear} ({@code groupOfLocations})
     * @param points       coordonnées WGS84 TPEG, dans l'ordre du document, sans doublon
     * @param direction    {@code tpegDirection}, ou {@code null}
     * @param ended        {@code lifeCycleManagement/end == true}
     * @param cancelled    {@code lifeCycleManagement/cancel == true}
     */
    public record SituationRecord(String id, int version, String datexType, String validityStatus, Instant startTime,
                                  Instant endTime, String locationType, List<Position> points, String roadNumber,
                                  String prRef, String direction, List<String> comments, boolean ended, boolean cancelled) {

        public boolean isClosed() {
            return ended || cancelled;
        }
    }

    public static List<Entry> parse(String document) {
        var entries = new ArrayList<Entry>();
        for (var xml : RecordSplitter.split(document, "situation")) {
            var idMatcher = SITUATION_ID.matcher(xml);
            var recordId = idMatcher.find() ? idMatcher.group(1) : null;
            try {
                entries.add(new Entry(recordId, xml, read(XmlNode.parse(xml)), null));
            } catch (XMLStreamException | RuntimeException e) {
                entries.add(new Entry(recordId, xml, null, "MALFORMED_RECORD: " + e.getClass().getSimpleName()));
            }
        }
        return entries;
    }

    private static Situation read(XmlNode node) {
        var id = node.attribute("id").orElseThrow(() -> new IllegalArgumentException("situation sans id"));
        var version = Integer.parseInt(node.attribute("version").orElseThrow());
        var records = node.children("situationRecord").stream().map(SituationParser::record).toList();
        return new Situation(id, version, node.textAt("overallSeverity").orElse(null),
                node.textAt("situationVersionTime").map(MeasuredDataParser::instant).orElse(null), records);
    }

    private static SituationRecord record(XmlNode node) {
        var validity = node.child("validity");
        var timeSpec = validity.flatMap(v -> v.child("validityTimeSpecification"));
        var location = node.child("groupOfLocations");
        var points = new LinkedHashSet<Position>();
        location.ifPresent(l -> l.findAll("pointCoordinates").forEach(p -> {
            try {
                var lat = Double.parseDouble(p.textAt("latitude").orElseThrow());
                var lon = Double.parseDouble(p.textAt("longitude").orElseThrow());
                if (Double.isFinite(lat) && lat >= -90.0 && lat <= 90.0
                        && Double.isFinite(lon) && lon >= -180.0 && lon <= 180.0) {
                    points.add(new Position(lat, lon));
                }
            } catch (RuntimeException ignored) {
                // Un point malformé ou hors bornes WGS84 est ignoré sans rejeter toute la situation.
            }
        }));
        var comments = extractComments(node);
        var lifecycle = node.child("management").flatMap(m -> m.child("lifeCycleManagement"));
        var ended = lifecycle.flatMap(l -> l.textAt("end")).map("true"::equalsIgnoreCase).orElse(false);
        var cancelled = lifecycle.flatMap(l -> l.textAt("cancel")).map("true"::equalsIgnoreCase).orElse(false);
        return new SituationRecord(
                node.attribute("id").orElseThrow(() -> new IllegalArgumentException("situationRecord sans id")),
                Integer.parseInt(node.attribute("version").orElse("0")),
                node.attribute("type").orElse(""),
                validity.flatMap(v -> v.textAt("validityStatus")).orElse(null),
                timeSpec.flatMap(t -> t.textAt("overallStartTime")).map(MeasuredDataParser::instant).orElse(null),
                timeSpec.flatMap(t -> t.textAt("overallEndTime")).map(MeasuredDataParser::instant).orElse(null),
                location.flatMap(l -> l.attribute("type")).orElse(null),
                List.copyOf(points),
                location.flatMap(l -> l.find("roadNumber")).map(XmlNode::text).orElse(null),
                location.flatMap(l -> l.find("referentIdentifier")).map(XmlNode::text).filter(t -> !t.isEmpty()).orElse(null),
                location.flatMap(l -> l.find("tpegDirection")).map(XmlNode::text).orElse(null),
                comments,
                ended,
                cancelled);
    }

    private static List<String> extractComments(XmlNode node) {
        var comments = new ArrayList<String>();
        for (var comment : node.children("generalPublicComment")) {
            var values = comment.findAll("value").stream()
                    .filter(v -> !v.text().isEmpty())
                    .toList();
            var frValues = values.stream()
                    .filter(v -> v.attribute("lang").map(l -> l.strip().toLowerCase(Locale.ROOT).startsWith("fr")).orElse(false))
                    .toList();
            var chosen = frValues.isEmpty() ? values : frValues;
            chosen.forEach(v -> comments.add(v.text()));
        }
        return List.copyOf(comments);
    }
}
