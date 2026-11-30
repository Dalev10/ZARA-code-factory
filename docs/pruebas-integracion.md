# Pruebas de integración

Las pruebas de integración ejercitan el sistema con sus dependencias reales: PostgreSQL 16 en un
contenedor (Testcontainers), el contexto completo de Spring, la cadena de seguridad y las
migraciones de Flyway. No hay base en memoria ni repositorios simulados: lo que pasa aquí pasa
igual contra Supabase.

## Clasificación

| Nivel | Qué prueba | Herramientas | Clases | Métodos de prueba | Dónde corre |
|---|---|---|---|---|---|
| **HTTP de extremo a extremo** | Petición → seguridad (JWT, scopes, alcance por tienda) → servicio → PostgreSQL → respuesta JSON | `@SpringBootTest`, MockMvc, Testcontainers | 36 | 296 | Cada PR (`verificar`) |
| **Servicio con base real** | Concurrencia, reintentos, eventos entre módulos y consultas que solo se validan con PostgreSQL | `@SpringBootTest`, Testcontainers | 7 | 42 | Cada PR |
| **Persistencia** | Adaptadores JPA, consultas, restricciones e índices del esquema | `@DataJpaTest`, Testcontainers | 22 | 121 | Cada PR |
| **Migraciones** | Que una migración de Flyway transforme datos existentes como se espera | Flyway, Testcontainers | 5 | 8 | Cada PR |
| **Arquitectura** | Que ningún módulo use clases internas de otro | Spring Modulith (`ModularidadTest`) | 1 | 1 | Cada PR |
| **Aceptación (QA)** | Casos de prueba del equipo QA sobre la API levantada en un puerto real | REST Assured, Failsafe (`*IT`) | 18 | 53 (38 ejecutables) | Cada noche y a mano (`qa.yml`) |
| **Imagen Docker** | La imagen de producción arranca con compose, responde y aplica su configuración | `docker compose`, curl | — | 6 comprobaciones | Cada noche y a mano (`qa.yml`) |

Fuera de la integración quedan 88 clases de pruebas unitarias (591 métodos): dominio, servicios
con puertos simulados y filtros, sin contexto de Spring ni base de datos. Sin contar QA son 1059
métodos; Maven ejecuta 1097 pruebas porque los métodos parametrizados corren una vez por caso.

### Qué cubre el nivel HTTP

Cada controlador tiene su clase de prueba, que levanta la aplicación completa y llama por HTTP con
tokens reales. Las comprobaciones típicas:

- **Camino exitoso** de cada operación, con el cuerpo de la respuesta y, cuando aplica, el
  estado que queda en la base (por ejemplo, que eliminar devuelve 204 y luego el GET da 404).
- **Autorización**: 401 sin token, 403 sin el scope, 404 cuando el recurso es de una tienda en
  la que el usuario no opera.
- **Validación**: 400 con cuerpo inválido y mensaje en español.
- **Reglas de negocio**: 409 por duplicados o dependencias; idempotencia de ventas y
  solicitudes.
- **Flujos entre módulos**: `CicloAbastecimientoTest` recorre el ciclo de abastecimiento por
  HTTP, cada paso con el rol que lo hace, incluido un despacho parcial y una pérdida en tránsito,
  y comprueba después de cada paso que las cantidades cuadran; `VentaControllerTest` verifica que una venta repone el Almacén y abre o
  cierra la ventana de quiebre en la misma respuesta.

Los usuarios de prueba se crean con `soporte/UsuariosDePrueba` (rol o scopes exactos, tiendas y
token, sin login HTTP), que evita repetir el armado en cada clase.

### Pruebas agregadas en el Sprint 3

JaCoCo mostró 16 operaciones HTTP cuyo camino exitoso no ejecutaba ninguna prueba: solo tenían
probado el 404 o no tenían prueba. Se agregaron 10 pruebas en las clases existentes:

| Clase | Operaciones que ahora se ejecutan |
|---|---|
| `CategoriaControllerTest` | `GET /categorias/{id}` |
| `TemplateControllerTest` | `GET /templates`, `GET /templates/{id}`, `DELETE /templates/{id}` |
| `VarianteControllerTest` | `GET /variantes/{id}`, `PUT /variantes/{id}`, `DELETE /variantes/{id}` |
| `RolControllerTest` | `GET /roles`, `GET /roles/{id}` |
| `ScopeControllerTest` | `GET /scopes`, `GET /scopes/{id}` |
| `UsuarioControllerTest` | `GET /usuarios/{id}`, que además no expone hash de contraseña, secreto MFA ni intentos fallidos |
| `BodegaTiendaControllerTest` | `GET /bodegas-tienda/{id}` |
| `CentroDistribucionControllerTest` | `PUT /centros-distribucion/{id}`, que conserva su nodo |
| `SolicitudNoSatisfechaControllerTest` | `GET /solicitudes-no-satisfechas/{id}` |
| `VentaControllerTest` | `GET /ventanas-quiebre/{id}`, con 404 desde otra tienda |

Con eso, las 113 operaciones de los controladores tienen al menos una prueba que recorre su
camino exitoso.

### Casos QA

Los `*IT` de `src/test/java/.../qa/` son del equipo QA y siguen sus casos de prueba (CP-HU-xx).
Generan un reporte HTML con el resultado de cada caso (`target/reports/casos-prueba-sprint1.html`).
De los 53 casos, 15 están deshabilitados por el equipo QA con el motivo escrito en el
`@Disabled`: 14 son de la entidad "Producto" del Sprint 1, que el backend modela como Template y
Variante, y 1 pide un campo de inventario que la consulta de un CD no expone.

## Cómo correrlas

| Comando | Qué ejecuta | Tiempo aproximado |
|---|---|---|
| `./mvnw verify` | Unitarias, integración, arquitectura, cobertura mínima (85 %) y Checkstyle | 6 a 7 min |
| `./mvnw test -Dtest=VentaControllerTest` | Una clase | menos de 1 min |
| `./mvnw verify -P casos-qa-sprint1` | Solo los casos QA y su reporte | menos de 1 min |

Requieren Docker en ejecución: Testcontainers crea y borra un PostgreSQL por clase de prueba.

## En CI

| Workflow | Cuándo | Qué corre |
|---|---|---|
| `ci.yml` → *Build y verificación* | Cada PR y cada push a `develop` y `main` | `./mvnw verify`: todo menos QA e imagen. Es un check requerido para integrar |
| `qa.yml` → *Casos QA* | Cada noche (02:00, hora de Colombia) sobre `develop`, y a mano | Perfil `casos-qa-sprint1`. Publica el reporte HTML como artefacto y falla si algún caso falla |
| `qa.yml` → *Imagen Docker* | Igual | `docker compose up --build --wait` con secretos desechables. Comprueba health `UP`, 401 en métricas sin token, métricas con token, `JAVA_TOOL_OPTIONS` aplicadas, límite de 512 MB y usuario sin privilegios |

`qa.yml` no corre en cada PR: repite el build y construye la imagen, y lo que prueba (los casos
QA y la imagen) cambia poco entre un PR y otro. Una corrida nocturna detecta una regresión al día
siguiente sin alargar la espera de cada PR. Para correrlo a mano: **Actions → QA → Run
workflow**. El reporte queda en el resumen de la ejecución, como artefacto `reporte-casos-qa`.
La primera ejecución (manual, sobre `develop`) pasó con los dos jobs en verde: casos QA en 58 s e
imagen en 1 min 27 s ([`evidencias/f5-pruebas/`](evidencias/f5-pruebas/)).

La prueba de imagen cubre lo que nada probaba antes de llegar a Render: que el `Dockerfile`
construya, que la imagen arranque con sus opciones de la JVM ([`contenedores.md`](contenedores.md))
y que el endpoint de métricas siga protegido ([`observabilidad.md`](observabilidad.md)).
