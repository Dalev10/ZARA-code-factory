package com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.adapter;

import com.codefactory.supplychain.identity.application.port.out.AccessTokenRevocadoRepositoryPort;
import com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.entity.AccessTokenRevocadoEntity;
import com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.repository.AccessTokenRevocadoJpaRepository;
import com.codefactory.supplychain.shared.security.AccessTokenRevocadoPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Lista de access tokens revocados. Se limpia sola: cada revocación borra las filas de
 * tokens que ya vencieron, que de todos modos el filtro rechazaría por su exp.
 *
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
@Component
@RequiredArgsConstructor
public class AccessTokenRevocadoRepositoryAdapter implements AccessTokenRevocadoRepositoryPort, AccessTokenRevocadoPort {

    private final AccessTokenRevocadoJpaRepository jpaRepository;
    private final Clock reloj;

    @Override
    @Transactional
    public void revocar(UUID jti, Instant expiraEn) {
        jpaRepository.borrarVencidos(reloj.instant());
        jpaRepository.save(new AccessTokenRevocadoEntity(jti, expiraEn));
    }

    @Override
    public boolean estaRevocado(UUID jti) {
        return jpaRepository.existsById(jti);
    }
}
