package fr.autoroutes.collector.datex;

import fr.autoroutes.collector.geo.Lambert93;
import fr.autoroutes.collector.model.MeasurementSite;
import fr.autoroutes.collector.model.Rejection;
import java.util.ArrayList;
import java.util.List;

/**
 * Référentiel des stations QTV-DIR ({@code refDir.csv}). Son en-tête nomme 20 colonnes pour 19 champs par ligne :
 * la lecture se fait par position, avec la correspondance établie à l'inventaire (docs/sources-trafic.md, 1.1), qui
 * reste une hypothèse jusqu'au contrôle géométrique de l'étape 4. Une ligne d'un autre nombre de champs est rejetée
 * plutôt que lue de travers.
 */
public final class RefDirParser {

    static final int FIELDS = 19;

    private RefDirParser() {
    }

    public record Result(List<MeasurementSite> sites, List<Rejection> rejections) {
    }

    public static Result parse(String sourceId, String csv, String referenceVersion) {
        var sites = new ArrayList<MeasurementSite>();
        var rejections = new ArrayList<Rejection>();
        var clean = csv != null && csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
        for (var line : clean.split("\\R")) {
            if (line.isBlank() || line.startsWith("code_pme;")) {
                continue;
            }
            var f = line.split(";", -1);
            if (f.length != FIELDS) {
                rejections.add(Rejection.measurement(sourceId, f[0], "SITE_FIELD_COUNT_" + f.length, "refDir.csv"));
                continue;
            }
            try {
                sites.add(new MeasurementSite(1, sourceId, f[0], blank(f[1]), blank(f[3]), blank(f[4]), integer(f[5]),
                        blank(f[6]), integer(f[7]), blank(f[9]), integer(f[12]), positive(integer(f[13])),
                        position(f[14], f[15]), blank(f[18]), referenceVersion));
            } catch (NumberFormatException e) {
                rejections.add(Rejection.measurement(sourceId, f[0], "SITE_NUMBER_FORMAT", "refDir.csv"));
            }
        }
        return new Result(sites, rejections);
    }

    private static MeasurementSite.Position position(String x, String y) {
        if (x.isBlank() || y.isBlank()) {
            return null;
        }
        var pos = Lambert93.toWgs84(Double.parseDouble(x), Double.parseDouble(y));
        return Double.isFinite(pos.latitude()) && Double.isFinite(pos.longitude()) ? pos : null;
    }

    private static String blank(String value) {
        return value.isBlank() ? null : value.strip();
    }

    private static Integer integer(String value) {
        return value.isBlank() ? null : (int) Math.round(Double.parseDouble(value));
    }

    /** {@code nb_voies} vaut 0 pour 1 065 stations sur 1 364 : un nombre de voies nul est une absence. */
    private static Integer positive(Integer value) {
        return value == null || value <= 0 ? null : value;
    }
}
