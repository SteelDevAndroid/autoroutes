package fr.autoroutes.collector.publish;

/**
 * Noms des topics, préfixés : le cluster est partagé avec Kafka SQL Explorer. Les rejets finissent par {@code .dlq},
 * seul suffixe que reconnaît son diagnostic de file morte.
 */
public record TopicNames(String prefix) {

    public TopicNames {
        prefix = prefix == null ? "" : prefix.strip();
    }

    public String raw() {
        return prefix + "traffic-raw";
    }

    public String measurements() {
        return prefix + "traffic-measurements";
    }

    public String events() {
        return prefix + "traffic-events";
    }

    public String sites() {
        return prefix + "traffic-sites";
    }

    public String health() {
        return prefix + "traffic-source-health";
    }

    public String measurementsDlq() {
        return measurements() + ".dlq";
    }

    public String eventsDlq() {
        return events() + ".dlq";
    }
}
