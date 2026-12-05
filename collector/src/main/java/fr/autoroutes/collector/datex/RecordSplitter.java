package fr.autoroutes.collector.datex;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Découpe un document DATEX II en enregistrements, texte inchangé. Chaque enregistrement est ensuite lu seul : un
 * enregistrement malformé part en rejet sans perdre les autres (critère 6), et le brut publié est l'octet près celui
 * du fournisseur. Le découpage suit la balise de l'enregistrement, quel que soit son préfixe.
 */
public final class RecordSplitter {

    private RecordSplitter() {
    }

    /** Fragments {@code <prefix:tag …>…</prefix:tag>} de premier niveau pour ce nom de balise (hors balises auto-fermantes). */
    public static List<String> split(String document, String tag) {
        var pattern = Pattern.compile(
                "<(?:[\\w.-]+:)?" + tag + "(?=[\\s>])(?:[^/>]|/(?!>))*?>.*?</(?:[\\w.-]+:)?" + tag + ">",
                Pattern.DOTALL);
        var matcher = pattern.matcher(document);
        var fragments = new ArrayList<String>();
        while (matcher.find()) {
            fragments.add(matcher.group());
        }
        return fragments;
    }

    /** Le document avant le premier enregistrement : en-tête de publication (période, horodatages). */
    public static String header(String document, String tag) {
        var matcher = Pattern.compile("<(?:[\\w.-]+:)?" + tag + "(?=[\\s>/])").matcher(document);
        return matcher.find() ? document.substring(0, matcher.start()) : document;
    }
}
