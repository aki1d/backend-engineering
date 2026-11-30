package io.github.aki1d.backend.catalog;

import java.time.Duration;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@Configuration(proxyBeanMethods = false)
@EnableCaching
class CacheConfig {

  static final String PRODUCTS = "products";
  private static final Duration PRODUCT_TTL = Duration.ofMinutes(10);

  /**
   * Cache-aside with two safety nets:
   *
   * <ul>
   *   <li><b>Transaction-aware:</b> evictions run after the database commit. Evicting before the
   *       commit lets a concurrent reader load the old row and put it back into the cache, where it
   *       would stay stale until the TTL expires.
   *   <li><b>TTL:</b> bounds staleness for any update path that forgets to evict.
   * </ul>
   */
  @Bean
  RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
    RedisCacheConfiguration defaults =
        RedisCacheConfiguration.defaultCacheConfig()
            .prefixCacheNameWith("cache:")
            .disableCachingNullValues();
    return RedisCacheManager.builder(connectionFactory)
        .cacheDefaults(defaults)
        .withCacheConfiguration(PRODUCTS, defaults.entryTtl(PRODUCT_TTL))
        .transactionAware()
        .build();
  }
}
