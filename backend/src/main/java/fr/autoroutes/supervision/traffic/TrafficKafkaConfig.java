package fr.autoroutes.supervision.traffic;

import java.util.HashMap;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Fabrique de conteneurs Kafka dédiée au module trafic : groupe distinct des péages, lecture depuis le début pour les
 * topics compactés ({@code traffic-sites}, {@code traffic-events}, {@code traffic-source-health}) et tolérance aux topics
 * absents si le profil {@code traffic} n'a pas encore démarré.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "supervision.traffic.enabled", havingValue = "true", matchIfMissing = true)
class TrafficKafkaConfig {

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> trafficKafkaListenerContainerFactory(
            ConsumerFactory<?, ?> defaultConsumerFactory) {
        // Réutilise les propriétés résolues par Spring Boot (KafkaConnectionDetails/@ServiceConnection et SASL/TLS).
        var props = new HashMap<>(defaultConsumerFactory.getConfigurationProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "autoroutes-supervision-traffic");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        // Évite toute collision d'appartenance statique avec TollEventListener.
        props.remove(ConsumerConfig.GROUP_INSTANCE_ID_CONFIG);

        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(props));
        factory.setConcurrency(1);
        var backoff = new ExponentialBackOff(500L, 2.0);
        backoff.setMaxInterval(5_000L);
        backoff.setMaxElapsedTime(15_000L);
        var errorHandler = new DefaultErrorHandler(backoff);
        errorHandler.addNotRetryableExceptions(DataIntegrityViolationException.class, IllegalArgumentException.class);
        factory.setCommonErrorHandler(errorHandler);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.BATCH);
        factory.getContainerProperties().setMissingTopicsFatal(false);
        return factory;
    }
}
