package fr.autoroutes.collector.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import fr.autoroutes.collector.CollectorProperties;
import fr.autoroutes.collector.dir.DirSources;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CollectionSchedulerTest {

    @Test
    void stopAttendLaFinDeLaCollecteEnCoursEtRefuseDeNouveauxTicks() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new AtomicBoolean();
        var calls = new AtomicInteger();

        var connector = new TrafficSourceConnector() {
            @Override
            public SourceDescriptor descriptor() {
                return DirSources.qtv(URI.create("http://127.0.0.1/"));
            }

            @Override
            public FetchResult fetch(FetchContext context) throws Exception {
                calls.incrementAndGet();
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
                finished.set(true);
                return FetchResult.nothingNew(() -> { });
            }
        };

        var runner = new SourceRunner(connector, mock(TrafficPublisher.class), Duration.ZERO,
                new CollectorProperties.Failure(Duration.ofSeconds(1), Duration.ofSeconds(5), 3, Duration.ofMinutes(1)),
                Clock.systemUTC());
        var scheduler = new CollectionScheduler(List.of(runner), List.of(), mock(TrafficPublisher.class));

        scheduler.tick();
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

        var stopping = Thread.ofPlatform().start(scheduler::stop);
        Thread.sleep(50);
        assertThat(finished.get()).isFalse();
        assertThat(scheduler.isRunning()).isFalse();

        release.countDown();
        stopping.join(5_000);
        assertThat(finished.get()).isTrue();

        scheduler.tick();
        Thread.sleep(50);
        assertThat(calls.get()).isEqualTo(1);
    }
}
