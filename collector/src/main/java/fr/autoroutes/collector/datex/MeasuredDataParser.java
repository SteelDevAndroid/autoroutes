package fr.autoroutes.collector.datex;

import fr.autoroutes.collector.datex.QtvDocument.Entry;
import fr.autoroutes.collector.datex.QtvDocument.SiteMeasurement;
import fr.autoroutes.collector.datex.QtvDocument.Value;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.xml.stream.XMLStreamException;

/**
 * Lecture des {@code MeasuredDataPublication} DATEX II 2.x (QTV-DIR, Traficolor). Aucune règle métier ici : les valeurs
 * sortent telles que publiées, zéros compris.
 */
public final class MeasuredDataParser {

    private static final Pattern SITE_ID = Pattern.compile("measurementSiteReference[^>]*\\bid=\"([^\"]+)\"");

    private MeasuredDataParser() {
    }

    /** Vérifie qu'une réponse 200 est bien une publication DATEX II {@code MeasuredDataPublication} (et non une page HTML). */
    public static boolean isValidPublication(String document) {
        return document != null && document.contains("MeasuredDataPublication");
    }

    public static QtvDocument parse(String document) {
        var header = RecordSplitter.header(document, "siteMeasurements");
        // QTV-DIR : la période est dans l'abonnement ; publicationTime y vaut le début de période (inventaire, 1.1).
        var start = firstTime(header, "subscriptionStartTime");
        var end = firstTime(header, "subscriptionStopTime");
        var entries = new ArrayList<Entry>();
        for (var xml : RecordSplitter.split(document, "siteMeasurements")) {
            var idMatcher = SITE_ID.matcher(xml);
            var recordId = idMatcher.find() ? idMatcher.group(1) : null;
            try {
                entries.add(new Entry(recordId, xml, read(XmlNode.parse(xml), recordId), null));
            } catch (XMLStreamException | RuntimeException e) {
                entries.add(new Entry(recordId, xml, null, "MALFORMED_RECORD: " + e.getClass().getSimpleName()));
            }
        }
        return new QtvDocument(start, end, entries);
    }

    private static SiteMeasurement read(XmlNode node, String siteId) {
        if (siteId == null) {
            throw new IllegalArgumentException("measurementSiteReference sans id");
        }
        var observedAt = node.textAt("measurementTimeDefault").map(MeasuredDataParser::instant).orElse(null);
        Value flow = null;
        Value speed = null;
        String status = null;
        for (var basic : node.findAll("basicData")) {
            var type = basic.attribute("type").orElse("");
            switch (type) {
                case "TrafficFlow" -> {
                    var parsed = value(basic, "vehicleFlow", "vehicleFlowRate").orElse(null);
                    if (parsed != null) {
                        flow = parsed;
                    }
                }
                case "TrafficSpeed" -> {
                    var parsed = value(basic, "averageVehicleSpeed", "speed").orElse(null);
                    if (parsed != null) {
                        speed = parsed;
                    }
                }
                case "TrafficStatus" -> {
                    var parsed = basic.find("trafficStatusValue").map(XmlNode::text).filter(t -> !t.isEmpty()).orElse(null);
                    if (parsed != null) {
                        status = parsed;
                    }
                }
                default -> { }
            }
        }
        return new SiteMeasurement(siteId, observedAt, flow, speed, status);
    }

    private static Optional<Value> value(XmlNode basic, String container, String leaf) {
        return basic.find(container).flatMap(c -> c.find(leaf).map(v -> new Value(Double.parseDouble(v.text()),
                c.attribute("numberOfInputValuesUsed").map(Integer::valueOf).orElse(null))));
    }

    static Instant instant(String text) {
        try {
            return OffsetDateTime.parse(text.strip()).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Instant firstTime(String header, String tag) {
        var matcher = Pattern.compile("<(?:[\\w.-]+:)?" + tag + ">([^<]+)<").matcher(header);
        return matcher.find() ? instant(matcher.group(1)) : null;
    }
}
