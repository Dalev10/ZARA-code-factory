package com.codefactory.supplychain.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LimiteIntentosLoginFilterTest {

    // 10:00:15 de un día cualquiera, en milisegundos.
    private static final long INICIO = 1_700_000_000_000L - 1_700_000_000_000L % 60_000 + 15_000;

    private final Clock reloj = mock(Clock.class);
    private final LimiteIntentosLoginFilter filtro = new LimiteIntentosLoginFilter(2, "True-Client-IP", reloj);

    @Test
    void superadoElLimiteResponde429ConRetryAfterHastaElMinutoSiguiente() throws Exception {
        when(reloj.millis()).thenReturn(INICIO);

        assertThat(intentar("/api/v1/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
        assertThat(intentar("/api/v1/auth/login/mfa", "1.1.1.1").getStatus()).isEqualTo(200);
        MockHttpServletResponse tercero = intentar("/api/v1/auth/login", "1.1.1.1");

        assertThat(tercero.getStatus()).isEqualTo(429);
        assertThat(tercero.getHeader("Retry-After")).isEqualTo("45");
        assertThat(tercero.getContentAsString()).contains("\"mensaje\"");
    }

    @Test
    void cadaIpTieneSuPropioContador() throws Exception {
        when(reloj.millis()).thenReturn(INICIO);
        intentar("/api/v1/auth/login", "1.1.1.1");
        intentar("/api/v1/auth/login", "1.1.1.1");

        assertThat(intentar("/api/v1/auth/login", "2.2.2.2").getStatus()).isEqualTo(200);
    }

    @Test
    void elContadorSeReiniciaEnElMinutoSiguiente() throws Exception {
        when(reloj.millis()).thenReturn(INICIO);
        intentar("/api/v1/auth/login", "1.1.1.1");
        intentar("/api/v1/auth/login", "1.1.1.1");
        intentar("/api/v1/auth/login", "1.1.1.1");

        when(reloj.millis()).thenReturn(INICIO + 45_000);
        assertThat(intentar("/api/v1/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
    }

    @Test
    void sinLaCabeceraDelProxyUsaLaIpDeLaConexion() throws Exception {
        when(reloj.millis()).thenReturn(INICIO);
        intentar("/api/v1/auth/login", null);
        intentar("/api/v1/auth/login", null);

        assertThat(intentar("/api/v1/auth/login", null).getStatus()).isEqualTo(429);
        assertThat(intentar("/api/v1/auth/login", "3.3.3.3").getStatus()).isEqualTo(200);
    }

    @Test
    void noCuentaOtrasRutasNiOtrosMetodos() {
        MockHttpServletRequest refresh = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        MockHttpServletRequest getLogin = new MockHttpServletRequest("GET", "/api/v1/auth/login");

        assertThat(filtro.shouldNotFilter(refresh)).isTrue();
        assertThat(filtro.shouldNotFilter(getLogin)).isTrue();
    }

    private MockHttpServletResponse intentar(String ruta, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", ruta);
        if (ip != null) {
            request.addHeader("True-Client-IP", ip);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filtro.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
