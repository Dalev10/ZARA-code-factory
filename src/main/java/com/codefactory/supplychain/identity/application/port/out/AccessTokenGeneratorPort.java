package com.codefactory.supplychain.identity.application.port.out;

import com.codefactory.supplychain.identity.domain.model.Usuario;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
public interface AccessTokenGeneratorPort {

    String generar(Usuario usuario);

    /** El jti y el vencimiento de un access token emitido por el sistema y vigente; vacío si no lo es. */
    Optional<AccessTokenLeido> leer(String accessToken);

    record AccessTokenLeido(UUID jti, Instant expiraEn) {
    }
}
