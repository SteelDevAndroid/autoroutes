package fr.autoroutes.supervision.aggregation;

import fr.autoroutes.supervision.ingestion.IncomingEvent;
import fr.autoroutes.supervision.ingestion.QuarantineStore;
import fr.autoroutes.supervision.ingestion.TollEventSink;
import fr.autoroutes.supervision.referentiel.AliasesUpdated;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Rejoue les événements en quarantaine après une mise à jour de la table d'alias (déduplication active). */
@Component
public class QuarantineReplayer {

    private static final Logger LOG = LoggerFactory.getLogger(QuarantineReplayer.class);
    private static final int MAX_REPLAY = 100_000;

    private final QuarantineStore quarantine;
    private final TollEventSink sink;
    private final AtomicBoolean replaying = new AtomicBoolean();
    private final AtomicBoolean pendingAnother = new AtomicBoolean();

    QuarantineReplayer(QuarantineStore quarantine, TollEventSink sink) {
        this.quarantine = quarantine;
        this.sink = sink;
    }

    @EventListener
    void onAliasesUpdated(AliasesUpdated event) {
        LOG.info("Table d'alias {} active : rejeu de la quarantaine", event.version());
        replayAsync();
    }

    public void replayAsync() {
        if (!replaying.compareAndSet(false, true)) {
            pendingAnother.set(true);
            return;
        }
        Thread.ofVirtual().name("quarantine-replay").start(() -> {
            try {
                do {
                    pendingAnother.set(false);
                    replay();
                } while (pendingAnother.get());
            } finally {
                replaying.set(false);
                if (pendingAnother.compareAndSet(true, false)) {
                    replayAsync();
                }
            }
        });
    }

    /** @return nombre d'événements soumis à l'écrivain */
    int replay() {
        var pending = quarantine.pending(MAX_REPLAY);
        pending.forEach(event -> sink.submit(IncomingEvent.fromQuarantine(event)));
        if (pending.size() >= MAX_REPLAY) {
            LOG.warn("Plafond de rejeu de quarantaine atteint ({}) : les événements restants seront rejoués au prochain import",
                    MAX_REPLAY);
        } else {
            LOG.info("{} événements de quarantaine rejoués", pending.size());
        }
        return pending.size();
    }
}
