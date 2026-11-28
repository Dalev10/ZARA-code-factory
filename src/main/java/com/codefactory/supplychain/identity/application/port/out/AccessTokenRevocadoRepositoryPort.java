package com.codefactory.supplychain.identity.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
public interface AccessTokenRevocadoRepositoryPort {

    /** Revoca el access token hasta su vencimiento; después ya no hace falta recordarlo. */
    void revocar(UUID jti, Instant expiraEn);
}
