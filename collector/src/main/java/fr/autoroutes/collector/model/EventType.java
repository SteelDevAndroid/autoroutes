package fr.autoroutes.collector.model;

/**
 * Liste fermée des classes DATEX II rencontrées dans l'agrégat Événementiel DIR du 4 décembre 2026
 * (docs/sources-trafic.md). Une autre classe donne {@link #OTHER} et un rejet informatif : la liste s'étend sur constat.
 */
public enum EventType {
    MaintenanceWorks, ConstructionWorks, RoadOrCarriagewayOrLaneManagement, ReroutingManagement, SpeedManagement,
    GeneralNetworkManagement, GeneralInstructionOrMessageToRoadUsers, VehicleObstruction, GeneralObstruction,
    EnvironmentalObstruction, InfrastructureDamageObstruction, AnimalPresenceObstruction, Accident, AbnormalTraffic,
    WeatherRelatedRoadConditions, NonWeatherRelatedRoadConditions, RoadsideServiceDisruption, OTHER;

    public static EventType of(String datexType) {
        for (var value : values()) {
            if (value != OTHER && value.name().equals(datexType)) {
                return value;
            }
        }
        return OTHER;
    }
}
