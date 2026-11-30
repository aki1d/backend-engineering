package io.github.aki1d.backend.security;

import io.github.aki1d.backend.ratelimit.RateLimitFilter;
import io.github.aki1d.backend.ratelimit.RateLimitProperties;
import io.github.aki1d.backend.ratelimit.RedisRateLimiter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

  static final String ROLES_CLAIM = "roles";

  @Bean
  SecurityFilterChain apiSecurity(
      HttpSecurity http,
      RedisRateLimiter rateLimiter,
      RateLimitProperties rateLimitProperties,
      MeterRegistry meterRegistry)
      throws Exception {
    return http
        // Stateless bearer-token API: no cookies, so no CSRF exposure and no server sessions.
        .csrf(csrf -> csrf.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers("/api/v1/auth/register", "/api/v1/auth/login")
                    .permitAll()
                    .requestMatchers("/api/v1/auth/refresh", "/api/v1/auth/logout")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/products/**", "/api/v2/products/**")
                    .permitAll()
                    .requestMatchers(
                        "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                    .permitAll()
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                    .permitAll()
                    // The WebSocket handshake is public; STOMP CONNECT frames are authenticated
                    // by StompAuthenticationInterceptor.
                    .requestMatchers("/ws/**")
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(
            oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
        // After authentication, so authenticated callers are limited per user, not per IP.
        .addFilterAfter(
            new RateLimitFilter(rateLimiter, rateLimitProperties, meterRegistry),
            BearerTokenAuthenticationFilter.class)
        .build();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    // Delegating encoder: bcrypt today, and stored hashes carry an {id} prefix, so the algorithm
    // can be upgraded later without invalidating existing passwords.
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();
  }

  static JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
    authorities.setAuthoritiesClaimName(ROLES_CLAIM);
    authorities.setAuthorityPrefix("ROLE_");
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(authorities);
    return converter;
  }
}
