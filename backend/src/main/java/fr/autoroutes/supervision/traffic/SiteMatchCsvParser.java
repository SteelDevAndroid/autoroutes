package fr.autoroutes.supervision.traffic;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Lit {@code referentiel/trafic/rattachements-dir.csv} produit hors ligne à l'étape 4 (séparateur {@code ;},
 * en-tête en commentaire {@code # graphe=... refDir=...}). Une station DIR appartient par définition au réseau non concédé.
 */
final class SiteMatchCsvParser {

    static final String DEFAULT_SOURCE_ID = "dir-qtv";
    static final String NON_CONCEDED = "NON_CONCEDED";

    private static final Pattern GRAPH_PATTERN = Pattern.compile("graphe=(\\S+)");
    private static final Pattern REF_PATTERN = Pattern.compile("refDir=(.+?)(?:\\s+\\w+=|$)");

    private SiteMatchCsvParser() {
    }

    static List<TrafficPayloads.SiteMatch> parse(List<String> lines, String sourceId) {
        String graphVersion = null;
        String refVersion = null;
        boolean headerSeen = false;
        var matches = new ArrayList<TrafficPayloads.SiteMatch>();
        for (var raw : lines) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            if (raw.startsWith("#")) {
                var graphMatcher = GRAPH_PATTERN.matcher(raw);
                if (graphMatcher.find()) {
                    graphVersion = graphMatcher.group(1);
                }
                var refMatcher = REF_PATTERN.matcher(raw);
                if (refMatcher.find()) {
                    refVersion = refMatcher.group(1).strip();
                }
                continue;
            }
            var fields = splitCsvLine(raw);
            if (!headerSeen) {
                headerSeen = true;
                if (fields.size() >= 2 && "siteId".equals(fields.get(0))) {
                    continue;
                }
                throw new IllegalArgumentException("En-tête rattachements-dir.csv inattendu : " + raw);
            }
            if (fields.size() < 9) {
                throw new IllegalArgumentException("Ligne rattachement incomplète (" + fields.size() + " colonnes) : " + raw);
            }
            matches.add(new TrafficPayloads.SiteMatch(
                    sourceId,
                    fields.get(0),
                    blankToNull(fields.get(1)),
                    blankToNull(fields.get(2)),
                    blankToNull(fields.get(3)),
                    null,
                    NON_CONCEDED,
                    blankToNull(fields.get(4)),
                    blankToNull(fields.get(5)),
                    parseDouble(fields.get(6)),
                    parseDouble(fields.get(7)),
                    parseDouble(fields.get(8)),
                    graphVersion,
                    refVersion));
        }
        return matches;
    }

    static List<String> splitCsvLine(String line) {
        var fields = new ArrayList<String>();
        var current = new StringBuilder();
        boolean inQuotes = false;
        for (var i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ';' && !inQuotes) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static Double parseDouble(String value) {
        return value == null || value.isBlank() ? null : Double.valueOf(value.strip());
    }
}
