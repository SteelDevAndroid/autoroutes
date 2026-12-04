package fr.autoroutes.collector.dir;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

final class HttpDates {

    private HttpDates() {
    }

    /** {@code Last-Modified} (RFC 1123) en instant, ou {@code null}. */
    static Instant parse(String header) {
        if (header == null) {
            return null;
        }
        try {
            return ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
