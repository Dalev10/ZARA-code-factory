package com.codefactory.supplychain.identity.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
@Entity
@Table(name = "access_token_revocado")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AccessTokenRevocadoEntity {

    @Id
    private UUID jti;

    @Column(name = "expira_en", nullable = false)
    private Instant expiraEn;
}
