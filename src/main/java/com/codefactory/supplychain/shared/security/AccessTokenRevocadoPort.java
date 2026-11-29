package com.codefactory.supplychain.shared.security;

import java.util.UUID;

/**
 * Puerto transversal implementado por el módulo identity y consumido por
 * JwtAuthenticationFilter: un access token revocado (logout) deja de aceptarse aunque su
 * firma y su vencimiento sigan siendo válidos.
 *
 * Componentes transversales de tipo 'security', compartidos por todos los módulos.
 */
public interface AccessTokenRevocadoPort {

    boolean estaRevocado(UUID jti);
}
