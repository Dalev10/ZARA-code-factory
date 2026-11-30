package com.codefactory.supplychain.shared.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * /actuator/prometheus con su propia cadena de seguridad, antes de la de la API (@Order(1)).
 * Prometheus no puede iniciar sesión ni renovar un JWT, así que presenta un token estático
 * (METRICS_TOKEN) como "Authorization: Bearer". Ese token no es un JWT de usuario: no vence,
 * solo abre este endpoint y solo para GET. Sin METRICS_TOKEN el endpoint queda cerrado.
 *
 * Componentes transversales de tipo 'security', compartidos por todos los módulos.
 */
@Configuration
public class MetricasSecurityConfig {

    static final String RUTA = "/actuator/prometheus";

    @Bean
    @Order(1)
    public SecurityFilterChain metricasFilterChain(HttpSecurity http, @Value("${app.metrics.token:}") String token)
            throws Exception {
        return http
                .securityMatcher(RUTA)
                // CSRF queda activo: solo protege métodos que modifican, y aquí solo se admite GET.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                // No es un @Component: Spring Boot lo registraría también para todas las rutas.
                .addFilterBefore(new TokenMetricasFilter(token), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(errores -> errores.authenticationEntryPoint((request, response, excepcion) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                }))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, RUTA).authenticated()
                        .anyRequest().denyAll())
                .build();
    }

    static final class TokenMetricasFilter extends OncePerRequestFilter {

        private final byte[] huellaEsperada;

        TokenMetricasFilter(String token) {
            this.huellaEsperada = token == null || token.isBlank() ? null : huella(token);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String header = request.getHeader(HttpHeaders.AUTHORIZATION);
            // Se comparan las huellas SHA-256 con MessageDigest.isEqual: tiempo constante y misma longitud.
            if (huellaEsperada != null && header != null && header.startsWith("Bearer ")
                    && MessageDigest.isEqual(huellaEsperada, huella(header.substring("Bearer ".length())))) {
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated("prometheus", null, List.of()));
            }
            chain.doFilter(request, response);
        }

        private static byte[] huella(String valor) {
            try {
                return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
            } catch (NoSuchAlgorithmException imposible) {
                throw new IllegalStateException("SHA-256 es obligatorio en toda JVM", imposible);
            }
        }
    }
}
