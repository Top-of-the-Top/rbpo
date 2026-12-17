package vedu.infrastructure.web;

import static jakarta.servlet.DispatcherType.ASYNC;
import static jakarta.servlet.DispatcherType.ERROR;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import vedu.auth.application.ports.RateLimiter;
import vedu.auth.application.services.SessionService;

@Configuration
@EnableWebSecurity
public class WebSecurity {
  static final List<String> PUBLIC = List.of("/api/auth/login", "/api/auth/register", "/api/auth/verify",
      "/api/auth/resend", "/api/auth/logout", "/api/auth/refresh", "/api/auth/recover", "/api/auth/recover/set");

  @Bean
  SecurityFilterChain security(HttpSecurity http, SessionService sessions, RateLimiter limits,
                               @Value("${security.worker-key}") String workerKey,
                               @Value("${security.web-origin}") String origin,
                               @Value("${security.require-tls:true}") boolean requireTls,
                               @Value("${springdoc.api-docs.enabled:false}") boolean docs) {
    var cors = new CorsConfiguration();
    cors.setAllowedOrigins(List.of(origin));
    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
    cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Last-Event-ID"));
    cors.setExposedHeaders(List.of("Content-Disposition"));
    var configuration = new UrlBasedCorsConfigurationSource();
    configuration.registerCorsConfiguration("/api/**", cors);
    var authentication = new BearerFilter(sessions, limits, workerKey.getBytes(StandardCharsets.UTF_8), requireTls);
    return http
        .csrf(csrf -> csrf.disable())
        .cors(c -> c.configurationSource(configuration))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(c -> c.disable())
        .logout(logout -> logout.disable())
        .addFilterBefore(authentication, AnonymousAuthenticationFilter.class)
        .exceptionHandling(errors -> errors
            .authenticationEntryPoint((req, res, ex) -> BearerFilter.error(res, 401, "UNAUTHORIZED"))
            .accessDeniedHandler((req, res, ex) -> BearerFilter.error(res, 403, "FORBIDDEN_ACTION")))
        .authorizeHttpRequests(routes -> {
          routes.dispatcherTypeMatchers(ASYNC, ERROR).permitAll();
          if (docs) routes.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
          routes.requestMatchers(PUBLIC.toArray(String[]::new)).permitAll()
              .requestMatchers(HttpMethod.POST, "/internal/mail/**").hasRole("WORKER")
              .requestMatchers("/api/**").hasRole("USER")
              .anyRequest().denyAll();
        }).build();
  }
}
