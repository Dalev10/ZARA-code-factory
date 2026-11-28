package com.codefactory.supplychain.identity.application.port.in;

/**
 * Cualquiera de los dos puede faltar (null): se revoca lo que venga.
 *
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
public record LogoutComando(String refreshTokenValor, String accessToken) {
}
