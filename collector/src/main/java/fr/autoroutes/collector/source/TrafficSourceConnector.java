package fr.autoroutes.collector.source;

/**
 * Un fournisseur de trafic. Le connecteur acquiert, découpe, parse et normalise ; la planification, les nouvelles
 * tentatives, la santé et la publication relèvent du cadre de collecte, pour qu'un nouveau fournisseur n'ait que ce
 * contrat à écrire.
 */
public interface TrafficSourceConnector {

    SourceDescriptor descriptor();

    /** Lève une exception si la source est injoignable ou répond en erreur : le cadre compte l'échec. */
    FetchResult fetch(FetchContext context) throws Exception;
}
