package com.codefactory.supplychain.shared.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /actuator/prometheus: solo con METRICS_TOKEN, y publica las métricas propias del sistema. */
@SpringBootTest(properties = "app.metrics.token=" + MetricasPrometheusTest.TOKEN)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@DisplayName("Métricas para Prometheus")
class MetricasPrometheusTest {

    static final String TOKEN = "token-de-scrape-solo-para-pruebas";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired private MockMvc mockMvc;

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("sin token, con uno incorrecto o con otro esquema responde 401")
    void sinElTokenNoHayMetricas() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer otro-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Basic " + TOKEN))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("con el token publica métricas HTTP, de negocio y de seguridad")
    void conElTokenPublicaLasMetricas() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"nadie-registrado@ejemplo.com\", \"password\": \"ClaveCualquiera2026!\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("application=\"supply-chain-mvp\"")))
                .andExpect(content().string(containsString("http_server_requests_seconds_bucket")))
                .andExpect(content().string(containsString("supplychain_quiebres_activos")))
                .andExpect(content().string(containsString(
                        "supplychain_seguridad_login_fallidos_total{application=\"supply-chain-mvp\","
                                + "motivo=\"email_no_registrado\"}")));
    }

    @Test
    @DisplayName("solo admite GET: un POST con el token se rechaza")
    void soloAdmiteGet() throws Exception {
        mockMvc.perform(post("/actuator/prometheus").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("el token de métricas no abre la API")
    void elTokenNoSirveEnLaApi() throws Exception {
        mockMvc.perform(get("/api/v1/ventas").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("sin METRICS_TOKEN configurado el endpoint queda cerrado, aun con un Bearer vacío")
    void sinTokenConfiguradoQuedaCerrado() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/prometheus");
        request.addHeader("Authorization", "Bearer ");

        new MetricasSecurityConfig.TokenMetricasFilter("").doFilter(request, new MockHttpServletResponse(),
                new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
