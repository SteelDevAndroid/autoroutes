package fr.autoroutes.collector.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import fr.autoroutes.collector.CollectorProperties;
import fr.autoroutes.collector.dir.DirSources;
import fr.autoroutes.collector.http.ConditionalFetcher.HttpStatusException;
import fr.autoroutes.collector.model.SourceHealth.Status;
import fr.autoroutes.collector.model.TrafficMeasurement;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Le cadre de collecte, pas le connecteur, décide des nouvelles tentatives, de la suspension et de la santé. */
class SourceRunnerTest {

    private static final CollectorProperties.Failure FAILURE =
            new CollectorProperties.Failure(Duration.ofSeconds(30), Duration.ofMinutes(6), 3, Duration.ofMinutes(15));

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-04T12:00:00Z"));
    private final TrafficPublisher publisher = mock(TrafficPublisher.class);

    @Test
    void uneSourceQuiRepond500PasseEnErreurAvecUnDelaiCroissant() {
        var runner = new SourceRunner(failing(500), publisher, Duration.ofMinutes(1), FAILURE, clock);

        runner.runOnce();
        assertThat(runner.health().status()).isEqualTo(Status.ERROR);
        assertThat(runner.health().lastError()).contains("HTTP 500");
        assertThat(runner.health().nextAttemptAt()).isEqualTo(clock.instant().plusSeconds(30));
        assertThat(runner.isDue()).isFalse();

        clock.advance(Duration.ofSeconds(30));
        runner.runOnce();
        assertThat(runner.health().nextAttemptAt()).isEqualTo(clock.instant().plusSeconds(60));
    }

    @Test
    void apresNEchecsLaSourceEstSuspendueEtResuspendueSiElleEchoueEncore() {
        var runner = new SourceRunner(failing(503), publisher, Duration.ofMinutes(1), FAILURE, clock);
        for (var i = 0; i < 3; i++) {
            runner.runOnce();
            clock.advance(Duration.ofMinutes(10));
        }
        assertThat(runner.health().status()).isEqualTo(Status.SUSPENDED);

        clock.advance(Duration.ofMinutes(15));
        runner.runOnce();
        assertThat(runner.health().status()).isEqualTo(Status.SUSPENDED);
        assertThat(runner.health().nextAttemptAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(15)));
    }

    @Test
    void unSuccesRemetLaSourceActiveEtPublieLaSante() throws Exception {
        var connector = new Scripted(true);
        var runner = new SourceRunner(connector, publisher, Duration.ofMinutes(1), FAILURE, clock);
        runner.runOnce();
        connector.fail = false;
        clock.advance(Duration.ofMinutes(1));

        runner.runOnce();

        var health = runner.health();
        assertThat(health.status()).isEqualTo(Status.ACTIVE);
        assertThat(health.consecutiveFailures()).isZero();
        assertThat(health.lastSuccessAt()).isEqualTo(clock.instant());
        assertThat(health.nextAttemptAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(1)));
        assertThat(connector.acknowledged).isTrue();
        verify(publisher, org.mockito.Mockito.times(2)).publishHealth(any());
    }

    @Test
    void unePublicationKafkaEnEchecNAvancePasLEtatDuConnecteur() throws Exception {
        var connector = new Scripted(false);
        org.mockito.Mockito.doThrow(new java.util.concurrent.TimeoutException("Kafka")).when(publisher).publish(any(), any());
        var runner = new SourceRunner(connector, publisher, Duration.ofMinutes(1), FAILURE, clock);

        runner.runOnce();

        assertThat(connector.acknowledged).isFalse();
        assertThat(runner.health().status()).isEqualTo(Status.ERROR);
    }

    @Test
    void uneSourceEnPanneNEmpechePasLaPublicationDeSaSante() throws Exception {
        org.mockito.Mockito.doThrow(new RuntimeException("Kafka indisponible")).when(publisher).publishHealth(any());
        var runner = new SourceRunner(failing(500), publisher, Duration.ofMinutes(1), FAILURE, clock);

        runner.runOnce();

        verify(publisher, never()).publish(any(), any());
        assertThat(runner.health().status()).isEqualTo(Status.ERROR);
    }

    @Test
    void unFluxFigePasseEnStalePuisRevientActiveAvecMetriques() {
        var meters = new SimpleMeterRegistry();
        var connector = new Scripted(false);
        var runner = new SourceRunner(connector, publisher, Duration.ofMinutes(1), FAILURE, clock,
                Duration.ofMinutes(30), meters);

        // Premier passage avec donnée fraîche.
        connector.observedAt = clock.instant();
        runner.runOnce();
        assertThat(runner.health().status()).isEqualTo(Status.ACTIVE);
        assertThat(runner.health().lastDataAt()).isEqualTo(clock.instant());
        assertThat(runner.health().lastObservedAt()).isEqualTo(clock.instant());
        assertThat(meters.get("traffic.collector.source.status").tag("source", "dir-qtv").gauge().value()).isEqualTo(0.0);
        assertThat(meters.get("traffic.collector.records").tag("source", "dir-qtv").tag("kind", "measurement")
                .counter().count()).isEqualTo(1.0);

        // Le flux reste inchangé (304) au-delà de staleAfter -> STALE.
        connector.unchanged = true;
        clock.advance(Duration.ofMinutes(31));
        runner.runOnce();
        assertThat(runner.health().status()).isEqualTo(Status.STALE);
        assertThat(meters.get("traffic.collector.source.status").tag("source", "dir-qtv").gauge().value()).isEqualTo(1.0);

        // Une nouvelle mesure fraîche remet la source ACTIVE.
        connector.unchanged = false;
        connector.observedAt = clock.instant();
        runner.runOnce();
        assertThat(runner.health().status()).isEqualTo(Status.ACTIVE);
        assertThat(runner.health().lastDataAt()).isEqualTo(clock.instant());
        assertThat(meters.get("traffic.collector.source.status").tag("source", "dir-qtv").gauge().value()).isEqualTo(0.0);
    }

    @Test
    void healthNeBloquePasPendantUnPassageLong() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        TrafficSourceConnector slow = new TrafficSourceConnector() {
            @Override
            public SourceDescriptor descriptor() {
                return DirSources.qtv(URI.create("http://127.0.0.1/"));
            }

            @Override
            public FetchResult fetch(FetchContext context) throws Exception {
                entered.countDown();
                release.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return FetchResult.nothingNew(() -> { });
            }
        };
        var runner = new SourceRunner(slow, publisher, Duration.ofMinutes(1), FAILURE, clock);
        var worker = Thread.ofVirtual().start(runner::runOnce);
        assertThat(entered.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        try {
            var t0 = System.nanoTime();
            var health = runner.health();
            var elapsedMs = Duration.ofNanos(System.nanoTime() - t0).toMillis();
            assertThat(health.status()).isEqualTo(Status.ACTIVE);
            assertThat(elapsedMs).isLessThan(500L);
        } finally {
            release.countDown();
            worker.join(2000);
        }
    }

    private static TrafficSourceConnector failing(int status) {
        return new TrafficSourceConnector() {
            @Override
            public SourceDescriptor descriptor() {
                return DirSources.qtv(URI.create("http://127.0.0.1/"));
            }

            @Override
            public FetchResult fetch(FetchContext context) throws Exception {
                throw new HttpStatusException(URI.create("http://127.0.0.1/qtvDir.xml"), status);
            }
        };
    }

    private static final class Scripted implements TrafficSourceConnector {
        boolean fail;
        boolean unchanged;
        boolean acknowledged;
        Instant observedAt;

        Scripted(boolean fail) {
            this.fail = fail;
        }

        @Override
        public SourceDescriptor descriptor() {
            return DirSources.qtv(URI.create("http://127.0.0.1/"));
        }

        @Override
        public FetchResult fetch(FetchContext context) throws Exception {
            if (fail) {
                throw new java.io.IOException("connexion refusée");
            }
            if (unchanged) {
                return FetchResult.nothingNew(() -> acknowledged = true);
            }
            var measurements = observedAt == null ? List.<TrafficMeasurement>of() : List.of(new TrafficMeasurement(1,
                    "dir-qtv:S1:" + observedAt, "dir-qtv", "S1@" + observedAt, "S1", observedAt, 360, observedAt,
                    observedAt, 90.0, 100, null, "S1@" + observedAt));
            return new FetchResult(false, List.of(), measurements, List.of(), List.of(), List.of(), List.of(),
                    () -> acknowledged = true);
        }
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
