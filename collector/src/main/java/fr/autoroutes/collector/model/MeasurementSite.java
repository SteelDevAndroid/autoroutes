package fr.autoroutes.collector.model;

/**
 * Site de mesure d'une source, version de schéma 1. La position est {@code null} quand le référentiel n'en donne pas :
 * jamais devinée depuis le nom ou le numéro de route.
 *
 * @param referenceVersion {@code Last-Modified} du référentiel lu, pour savoir quand recalculer le rattachement
 */
public record MeasurementSite(int schemaVersion, String sourceId, String siteId, String operator, String roadRef,
                              String prStart, Integer prStartOffsetM, String prEnd, Integer prEndOffsetM,
                              String direction, Integer lengthM, Integer lanes, Position position,
                              String trafficolorCode, String referenceVersion) {

    public record Position(double latitude, double longitude) {
    }
}
