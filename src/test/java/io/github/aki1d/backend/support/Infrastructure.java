package io.github.aki1d.backend.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Real infrastructure for integration tests, in the same versions as {@code docker-compose.yml}.
 *
 * <p>Containers are started once per JVM and shared by every Spring test context. {@code
 * destroyMethod = ""} stops Spring from stopping a shared container when one context closes;
 * Testcontainers removes them when the JVM exits.
 */
@TestConfiguration(proxyBeanMethods = false)
public class Infrastructure {

  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");

  static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:8.8.4")).withExposedPorts(6379);

  static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.3.2");

  /** Stands in for the external payment provider. */
  public static final WireMockServer PAYMENT_PROVIDER =
      new WireMockServer(WireMockConfiguration.options().dynamicPort());

  static {
    POSTGRES.start();
    REDIS.start();
    KAFKA.start();
    PAYMENT_PROVIDER.start();
  }

  @Bean(destroyMethod = "")
  @ServiceConnection
  PostgreSQLContainer postgres() {
    return POSTGRES;
  }

  @Bean(destroyMethod = "")
  @ServiceConnection(name = "redis")
  GenericContainer<?> redis() {
    return REDIS;
  }

  @Bean(destroyMethod = "")
  @ServiceConnection
  KafkaContainer kafka() {
    return KAFKA;
  }
}
