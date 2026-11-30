-- ============================================================================
-- V41__crear_access_token_revocado.sql
-- Access tokens revocados antes de vencer (logout). Se identifica cada token por
-- su claim jti; la fila solo hace falta mientras el token seguiría vigente, así
-- que se guarda su vencimiento y las filas vencidas se borran al revocar otro.
-- ============================================================================

CREATE TABLE access_token_revocado (
    jti        UUID PRIMARY KEY,
    expira_en  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_access_token_revocado_expira_en
    ON access_token_revocado (expira_en);
