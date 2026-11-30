package io.github.aki1d.backend.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration(proxyBeanMethods = false)
class KafkaTopicsConfig {

  /**
   * Three partitions allow up to three consumers of a group to share the load. One replica suits
   * the single-broker local setup; production clusters use 3 replicas with min.insync.replicas=2 so
   * that acks=all survives the loss of one broker.
   */
  @Bean
  NewTopic ordersEventsTopic() {
    return TopicBuilder.name(OutboxRelay.TOPIC).partitions(3).replicas(1).build();
  }
}
