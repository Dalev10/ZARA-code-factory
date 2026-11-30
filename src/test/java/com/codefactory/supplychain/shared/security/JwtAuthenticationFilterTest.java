package com.codefactory.supplychain.shared.security;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private static final String SECRETO = "un-secreto-de-prueba-de-al-menos-32-bytes-de-largo";

    private final ContextoAutorizacionPort contextoAutorizacionPort = mock(ContextoAutorizacionPort.class);
    private final AccessTokenRevocadoPort accessTokenRevocadoPort = mock(AccessTokenRevocadoPort.class);
    private final JwtAuthenticationFilter filtro =
            new JwtAuthenticationFilter(SECRETO, contextoAutorizacionPort, accessTokenRevocadoPort);

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void unTokenValidoDejaAlUsuarioAutenticadoEnElContexto() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        String token = generarToken(usuarioId, Duration.ofMinutes(15));
        when(contextoAutorizacionPort.resolver(usuarioId))
                .thenReturn(Optional.of(new UsuarioActual(usuarioId, Set.of(), Set.of())));

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        filtro.doFilterInternal(request, response, chain);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getPrincipal()).isEqualTo(new UsuarioActual(usuarioId, Set.of(), Set.of()));
        verify(chain).doFilter(request, response);
    }

    @Test
    void unTokenValidoPueblaLasAutoridadesConLosScopesDelUsuario() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        String token = generarToken(usuarioId, Duration.ofMinutes(15));
        when(contextoAutorizacionPort.resolver(usuarioId)).thenReturn(Optional.of(
                new UsuarioActual(usuarioId, Set.of("usuarios:administrar", "roles:administrar"), Set.of())));

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        filtro.doFilterInternal(request, response, chain);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getAuthorities())
                .extracting(Object::toString)
                .containsExactlyInAnyOrder("usuarios:administrar", "roles:administrar");
    }

    @Test
    void unTokenValidoDeUnUsuarioQueYaNoEstaActivoNoAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        String token = generarToken(usuarioId, Duration.ofMinutes(15));
        when(contextoAutorizacionPort.resolver(usuarioId)).thenReturn(Optional.empty());

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        filtro.doFilterInternal(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void sinHeaderAuthorizationLaPeticionSigueAnonima() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn(null);

        filtro.doFilterInternal(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void unTokenExpiradoNoAutenticaYLaPeticionContinuaAnonima() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        String tokenExpirado = generarToken(usuarioId, Duration.ofMinutes(-15));

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + tokenExpirado);

        filtro.doFilterInternal(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void unTokenDeDesafioMfaNoSirveComoBearerAccessToken() throws Exception {
        SecretKey clave = Keys.hmacShaKeyFor(SECRETO.getBytes(StandardCharsets.UTF_8));
        Instant ahora = Instant.now();
        String tokenDeDesafio = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(JwtClaimTypes.EMISOR)
                .audience().add(JwtClaimTypes.AUDIENCIA).and()
                .subject(UUID.randomUUID().toString())
                .claim(JwtClaimTypes.CLAIM_TIPO, JwtClaimTypes.TIPO_MFA_CHALLENGE)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(ahora.plusSeconds(300)))
                .signWith(clave)
                .compact();

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + tokenDeDesafio);

        filtro.doFilterInternal(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void unTokenFirmadoConOtroSecretoNoAutentica() throws Exception {
        SecretKey otraClave = Keys.hmacShaKeyFor(
                "xx-secreto-de-prueba-de-al-menos-32-bytes-de-largo".getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(JwtClaimTypes.EMISOR)
                .audience().add(JwtClaimTypes.AUDIENCIA).and()
                .claim(JwtClaimTypes.CLAIM_TIPO, JwtClaimTypes.TIPO_ACCESO)
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(900)))
                .signWith(otraClave)
                .compact();

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        filtro.doFilterInternal(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void unTokenRevocadoNoAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        UUID jti = UUID.randomUUID();
        when(accessTokenRevocadoPort.estaRevocado(jti)).thenReturn(true);

        assertThat(autenticaCon(constructor(usuarioId, Duration.ofMinutes(15)).id(jti.toString()).compact(), usuarioId))
                .isFalse();
    }

    @Test
    void unTokenSinJtiNoAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();

        assertThat(autenticaCon(constructor(usuarioId, Duration.ofMinutes(15)).id(null).compact(), usuarioId))
                .isFalse();
    }

    @Test
    void unTokenDeOtroEmisorNoAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();

        assertThat(autenticaCon(constructor(usuarioId, Duration.ofMinutes(15)).issuer("otro-sistema").compact(),
                usuarioId)).isFalse();
    }

    @Test
    void unTokenParaOtraAudienciaNoAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();
        String token = constructor(usuarioId, Duration.ofMinutes(15)).audience().single("otra-api").compact();

        assertThat(autenticaCon(token, usuarioId)).isFalse();
    }

    @Test
    void elControlDeTokensValidosSiAutentica() throws Exception {
        UUID usuarioId = UUID.randomUUID();

        assertThat(autenticaCon(generarToken(usuarioId, Duration.ofMinutes(15)), usuarioId)).isTrue();
    }

    /** Con el usuario activo: si no autentica, es por el token. */
    private boolean autenticaCon(String token, UUID usuarioId) throws Exception {
        when(contextoAutorizacionPort.resolver(usuarioId))
                .thenReturn(Optional.of(new UsuarioActual(usuarioId, Set.of(), Set.of())));
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        filtro.doFilterInternal(request, mock(HttpServletResponse.class), mock(FilterChain.class));

        return SecurityContextHolder.getContext().getAuthentication() != null;
    }

    private static String generarToken(UUID usuarioId, Duration validezDesdeAhora) {
        return constructor(usuarioId, validezDesdeAhora).compact();
    }

    private static JwtBuilder constructor(UUID usuarioId, Duration validezDesdeAhora) {
        SecretKey clave = Keys.hmacShaKeyFor(SECRETO.getBytes(StandardCharsets.UTF_8));
        Instant ahora = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(JwtClaimTypes.EMISOR)
                .audience().add(JwtClaimTypes.AUDIENCIA).and()
                .subject(usuarioId.toString())
                .claim(JwtClaimTypes.CLAIM_TIPO, JwtClaimTypes.TIPO_ACCESO)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(ahora.plus(validezDesdeAhora)))
                .signWith(clave);
    }
}
