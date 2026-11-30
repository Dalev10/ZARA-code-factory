package com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.repository;

import com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.entity.AccessTokenRevocadoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

/**
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
public interface AccessTokenRevocadoJpaRepository extends JpaRepository<AccessTokenRevocadoEntity, UUID> {

    @Modifying
    @Query("delete from AccessTokenRevocadoEntity r where r.expiraEn < :ahora")
    int borrarVencidos(@Param("ahora") Instant ahora);
}
