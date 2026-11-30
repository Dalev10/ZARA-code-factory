# Entregables de arquitectura

Índice de los entregables de arquitectura de software. Cada uno vive junto al código que
describe, así que cambia en el mismo pull request que el sistema. La versión para entregar, con
portada y capturas, es el documento Word del equipo; este archivo es su fuente en el repositorio.

## Sprint 3

| # | Entregable | Dónde está | En una línea |
|---|---|---|---|
| 1 | Refinamiento de APIs | [`arquitectura/apis-priorizadas.md`](arquitectura/apis-priorizadas.md) y Swagger | 113 operaciones priorizadas; el 403 nombra el scope real; errores no previstos con `ErrorResponse` |
| 2 | Contenedores y orquestación | [`contenedores.md`](contenedores.md), `Dockerfile`, `docker-compose.yml` | JVM ajustada midiendo con 512 MB (arranque de 75 a 35 s); Render como orquestador; por qué no Kubernetes |
| 3 | Observabilidad con Prometheus y Grafana | [`observabilidad.md`](observabilidad.md), `observabilidad/` | Métricas de negocio y seguridad con token; Prometheus y Grafana en local; Grafana Cloud con 19 paneles y 9 alertas |
| 4 | Pruebas de integración | [`pruebas-integracion.md`](pruebas-integracion.md), `.github/workflows/qa.yml` | 71 clases contra PostgreSQL real; 1097 pruebas; casos QA y prueba de la imagen cada noche |
| 5 | Aseguramiento mediante tokens | [`arquitectura/modelo-tokens.md`](arquitectura/modelo-tokens.md) | JWT con `iss`, `aud` y `jti` revocable; límite por IP (H-03); CORS contra CSRF (H-04) |

El diagrama de despliegue ([`arquitectura/uml-despliegue.puml`](arquitectura/uml-despliegue.puml))
se actualizó con Grafana Cloud, el workflow QA, el módulo de logística y el esquema V41.
Evidencias en [`evidencias/`](evidencias/).

## Sprint 2

| # | Entregable | Dónde está | En una línea |
|---|---|---|---|
| 1 | Diagrama de despliegue | [`arquitectura/uml-despliegue.puml`](arquitectura/uml-despliegue.puml) | Render (una instancia), Supabase con TLS, Have I Been Pwned y la entrega continua real |
| 2 | APIs priorizadas | [`arquitectura/apis-priorizadas.md`](arquitectura/apis-priorizadas.md) | 89 operaciones en cuatro niveles por criticidad operativa |
| 3 | APIs REST | [`arquitectura/apis-priorizadas.md`](arquitectura/apis-priorizadas.md#las-tres-apis-rest-principales) y Swagger | 89 operaciones en 21 controladores; principales: Autenticación, Ventas e Inventario |
| 4 | CI/CD con GitHub Actions | [`ci-cd.md`](ci-cd.md) y [`../.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Verificación, Quality Gate de SonarCloud y despliegue en Render solo desde `main` |
| 5 | OWASP Top 10:2025 | [`arquitectura/owasp-top10-2025.md`](arquitectura/owasp-top10-2025.md) | Controles con evidencia y 13 hallazgos; sin críticos ni altos abiertos |
| 6 | Documentación de las APIs | [Swagger UI en producción](https://supplychain-api-dzmc.onrender.com/swagger-ui.html) | 89 de 89 operaciones documentadas; `OpenApiConfigTest` lo exige |

## Enlaces

- Producción: <https://supplychain-api-dzmc.onrender.com/swagger-ui.html>
- Contrato OpenAPI 3.1: <https://supplychain-api-dzmc.onrender.com/v3/api-docs>
- Calidad del código: [SonarCloud](https://sonarcloud.io/project/overview?id=Dalev10_ZARA-code-factory)

## Ver el diagrama

El diagrama es PlantUML. Se renderiza con la extensión *PlantUML* de VS Code (`Alt+D`), que
necesita Java y Graphviz, o pegando el archivo en el servidor oficial de PlantUML.
