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
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
        boolean acknowledged;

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
            return new FetchResult(false, java.util.List.of(), java.util.List.of(), java.util.List.of(),
                    java.util.List.of(), java.util.List.of(), java.util.List.of(), () -> acknowledged = true);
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
