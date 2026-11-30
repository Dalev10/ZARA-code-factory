package com.codefactory.supplychain.identity.infrastructure.adapter.out.security;

import com.codefactory.supplychain.identity.application.port.out.AccessTokenGeneratorPort;
import com.codefactory.supplychain.identity.domain.model.Email;
import com.codefactory.supplychain.identity.domain.model.EstadoUsuario;
import com.codefactory.supplychain.identity.domain.model.PasswordHash;
import com.codefactory.supplychain.identity.domain.model.Usuario;
import com.codefactory.supplychain.shared.security.JwtClaimTypes;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JjwtAccessTokenAdapterTest {

    private static final String SECRETO = "un-secreto-de-prueba-de-al-menos-32-bytes-de-largo";

    @Test
    void generaUnJwtValidoConLosClaimsEsperados() {
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(SECRETO, 15);
        Usuario usuario = Usuario.reconstruir(java.util.UUID.randomUUID(), Email.de("ana@ejemplo.com"),
                "Ana Pérez", PasswordHash.de("$2a$10$abcdefghijklmnopqrstuv"), EstadoUsuario.ACTIVO,
                0, null, false, null, null, Instant.now(), Instant.now());

        String token = adapter.generar(usuario);

        SecretKey clave = Keys.hmacShaKeyFor(SECRETO.getBytes(StandardCharsets.UTF_8));
        Claims claims = Jwts.parser().verifyWith(clave).build().parseSignedClaims(token).getPayload();

        assertThat(claims.getSubject()).isEqualTo(usuario.getId().toString());
        assertThat(claims.getIssuer()).isEqualTo(JwtClaimTypes.EMISOR);
        assertThat(claims.getAudience()).containsExactly(JwtClaimTypes.AUDIENCIA);
        assertThat(claims.getId()).isNotBlank();
        // Sin datos personales: el JWT se lee en base64 sin la clave.
        assertThat(claims).doesNotContainKey("email");
        assertThat(claims.get(JwtClaimTypes.CLAIM_TIPO, String.class)).isEqualTo(JwtClaimTypes.TIPO_ACCESO);
        assertThat(claims.getExpiration()).isAfter(new java.util.Date());
    }

    @Test
    void cadaTokenTieneSuPropioJti() {
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(SECRETO, 15);
        Usuario usuario = usuarioDePrueba();

        assertThat(adapter.leer(adapter.generar(usuario)).orElseThrow().jti())
                .isNotEqualTo(adapter.leer(adapter.generar(usuario)).orElseThrow().jti());
    }

    @Test
    void leerDevuelveElJtiYElVencimientoDeUnTokenPropio() {
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(SECRETO, 15);
        String token = adapter.generar(usuarioDePrueba());

        AccessTokenGeneratorPort.AccessTokenLeido leido = adapter.leer(token).orElseThrow();

        Claims claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRETO.getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        assertThat(leido.jti()).hasToString(claims.getId());
        assertThat(leido.expiraEn()).isEqualTo(claims.getExpiration().toInstant());
    }

    @Test
    void leerNoAceptaTokensAjenosVencidosNiDeOtroTipo() {
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(SECRETO, 15);
        String vencido = new JjwtAccessTokenAdapter(SECRETO, -1).generar(usuarioDePrueba());
        String deOtraClave = new JjwtAccessTokenAdapter("xx-secreto-de-prueba-de-al-menos-32-bytes-de-largo", 15)
                .generar(usuarioDePrueba());
        String desafioMfa = new JjwtMfaChallengeTokenAdapter(SECRETO, 5).generar(java.util.UUID.randomUUID());

        assertThat(adapter.leer(vencido)).isEmpty();
        assertThat(adapter.leer(deOtraClave)).isEmpty();
        assertThat(adapter.leer(desafioMfa)).isEmpty();
        assertThat(adapter.leer("no-es-un-jwt")).isEmpty();
    }

    private static Usuario usuarioDePrueba() {
        return Usuario.reconstruir(java.util.UUID.randomUUID(), Email.de("ana@ejemplo.com"),
                "Ana Pérez", PasswordHash.de("$2a$10$abcdefghijklmnopqrstuv"), EstadoUsuario.ACTIVO,
                0, null, false, null, null, Instant.now(), Instant.now());
    }

    @Test
    void unTokenFirmadoConOtroSecretoEsRechazado() {
        JjwtAccessTokenAdapter adapter = new JjwtAccessTokenAdapter(SECRETO, 15);
        Usuario usuario = Usuario.reconstruir(java.util.UUID.randomUUID(), Email.de("ana@ejemplo.com"),
                "Ana Pérez", PasswordHash.de("$2a$10$abcdefghijklmnopqrstuv"), EstadoUsuario.ACTIVO,
                0, null, false, null, null, Instant.now(), Instant.now());
        String token = adapter.generar(usuario);

        // Misma longitud que SECRETO (para que jjwt elija el mismo algoritmo HMAC
        // según el tamaño de la clave) pero contenido distinto, así la falla es
        // realmente de firma inválida y no de "clave demasiado corta".
        SecretKey claveIncorrecta = Keys.hmacShaKeyFor("xx-secreto-de-prueba-de-al-menos-32-bytes-de-largo".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> Jwts.parser().verifyWith(claveIncorrecta).build().parseSignedClaims(token))
                .isInstanceOf(SignatureException.class);
    }
}
