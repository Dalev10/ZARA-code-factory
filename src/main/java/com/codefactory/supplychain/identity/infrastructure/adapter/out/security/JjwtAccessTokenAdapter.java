package com.codefactory.supplychain.identity.infrastructure.adapter.out.security;

import com.codefactory.supplychain.identity.application.port.out.AccessTokenGeneratorPort;
import com.codefactory.supplychain.identity.domain.model.Usuario;
import com.codefactory.supplychain.shared.security.JwtClaimTypes;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Access token: sub (id del usuario), jti, iss, aud, typ, iat y exp. No lleva datos personales
 * (el email viaja en la respuesta del login) ni scopes, que se resuelven en cada request.
 *
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
@Component
public class JjwtAccessTokenAdapter implements AccessTokenGeneratorPort {

    private final SecretKey clave;
    private final Duration ttl;

    public JjwtAccessTokenAdapter(
            @Value("${app.security.jwt.secret}") String secreto,
            @Value("${app.security.jwt.access-token-ttl-minutos}") long ttlMinutos) {
        this.clave = Keys.hmacShaKeyFor(secreto.getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofMinutes(ttlMinutos);
    }

    @Override
    public String generar(Usuario usuario) {
        Instant ahora = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(JwtClaimTypes.EMISOR)
                .audience().add(JwtClaimTypes.AUDIENCIA).and()
                .subject(usuario.getId().toString())
                .claim(JwtClaimTypes.CLAIM_TIPO, JwtClaimTypes.TIPO_ACCESO)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(ahora.plus(ttl)))
                .signWith(clave)
                .compact();
    }

    @Override
    public Optional<AccessTokenLeido> leer(String accessToken) {
        try {
            Claims claims = Jwts.parser().verifyWith(clave)
                    .requireIssuer(JwtClaimTypes.EMISOR).requireAudience(JwtClaimTypes.AUDIENCIA)
                    .build().parseSignedClaims(accessToken).getPayload();
            if (claims.getId() == null
                    || !JwtClaimTypes.TIPO_ACCESO.equals(claims.get(JwtClaimTypes.CLAIM_TIPO, String.class))) {
                return Optional.empty();
            }
            return Optional.of(new AccessTokenLeido(UUID.fromString(claims.getId()), claims.getExpiration().toInstant()));
        } catch (JwtException | IllegalArgumentException tokenInvalido) {
            return Optional.empty();
        }
    }
}
