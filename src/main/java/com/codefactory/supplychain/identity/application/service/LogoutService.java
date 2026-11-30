package com.codefactory.supplychain.identity.application.service;

import com.codefactory.supplychain.identity.application.port.in.LogoutComando;
import com.codefactory.supplychain.identity.application.port.in.LogoutUseCase;
import com.codefactory.supplychain.identity.application.port.out.AccessTokenGeneratorPort;
import com.codefactory.supplychain.identity.application.port.out.AccessTokenRevocadoRepositoryPort;
import com.codefactory.supplychain.identity.application.port.out.RefreshTokenRepositoryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Revoca únicamente el refresh token presentado — nunca toda su familia (eso es
 * exclusivo de la detección de reuse en HU-05, que responde a un robo, no a un
 * cierre de sesión legítimo). Idempotente: no falla ni informa nada distinto si
 * el token ya no existe o ya estaba revocado, para no filtrar información sobre
 * el estado de una sesión ajena.
 *
 * Si llega también el access token, se revoca hasta su vencimiento: sin esto seguiría
 * sirviendo hasta 15 minutos después del cierre de sesión.
 *
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
@Service
@RequiredArgsConstructor
public class LogoutService implements LogoutUseCase {

    private final RefreshTokenRepositoryPort refreshTokenRepositoryPort;
    private final AccessTokenGeneratorPort accessTokenGeneratorPort;
    private final AccessTokenRevocadoRepositoryPort accessTokenRevocadoRepositoryPort;

    @Override
    public void logout(LogoutComando comando) {
        if (comando.refreshTokenValor() != null) {
            String hash = HashingSupport.sha256Hex(comando.refreshTokenValor());
            refreshTokenRepositoryPort.buscarPorTokenHash(hash)
                    .filter(token -> !token.estaRevocado())
                    .ifPresent(token -> refreshTokenRepositoryPort.guardar(token.revocar(Instant.now())));
        }
        if (comando.accessToken() != null) {
            accessTokenGeneratorPort.leer(comando.accessToken())
                    .ifPresent(leido -> accessTokenRevocadoRepositoryPort.revocar(leido.jti(), leido.expiraEn()));
        }
    }
}
