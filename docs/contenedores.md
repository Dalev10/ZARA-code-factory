# Contenedores y orquestación

La API se empaqueta en una sola imagen Docker. En local la orquesta Docker Compose; en
producción, Render, que construye esa misma imagen desde el `Dockerfile` del commit desplegado.

```
                local (docker compose)                         producción (Render)
 ┌────────────────────────────────────────────┐   ┌───────────────────────────────────────┐
 │  db (postgres:16) ◄── api (Dockerfile)     │   │  supplychain-api (Dockerfile, 512 MB) │
 │                        ▲                   │   │        │                              │
 │  perfil observabilidad: prometheus, grafana│   │        └──► Supabase PostgreSQL (TLS) │
 └────────────────────────────────────────────┘   └───────────────────────────────────────┘
```

## Imagen

| Decisión | Dónde | Por qué |
|---|---|---|
| Dos etapas: JDK para compilar, JRE para ejecutar | `Dockerfile` | La imagen final no lleva Maven, el JDK ni el código fuente |
| `eclipse-temurin:21-jre-alpine` | `Dockerfile` | JRE mínimo de la misma versión que el build (Java 21) |
| Usuario `app` sin privilegios | `Dockerfile` | Si alguien llega a ejecutar código en el contenedor, no es root |
| `HEALTHCHECK` contra `/actuator/health` | `Dockerfile` | Compose sabe si la API está sana; Render usa su propio *Health Check Path* |
| Sin secretos en la imagen | `.dockerignore` excluye `.env` | Los secretos llegan como variables de entorno del proveedor o de compose |
| Puerto `${PORT:-8080}` | `application.yml` | Render inyecta `PORT`; en local es 8080 |

## La JVM dentro del contenedor

La JVM lee los límites del contenedor (`UseContainerSupport`, activo por defecto desde Java 10)
y elige su configuración según ellos. Con los límites de Render gratuito, 512 MB y menos de una
CPU, elige:

- **Serial GC**: con menos de 2 CPU o menos de 1792 MB, la JVM no se considera "servidor" y no
  usa G1. Con una sola CPU es lo adecuado: no hay núcleos para recolectar en paralelo.
- **Heap máximo del 25 %**: 124 MiB de 512. En producción el heap oscilaba entre 64 y 100 MiB
  (captura en [`evidencias/f3-observabilidad/`](evidencias/f3-observabilidad/)): el 80 % del
  máximo, cerca del umbral de la alerta `MemoriaHeapAlta` (90 %).

El `Dockerfile` fija tres opciones en `JAVA_TOOL_OPTIONS`:

| Opción | Efecto |
|---|---|
| `-XX:MaxRAMPercentage=50` | Heap máximo de 248 MiB |
| `-XX:TieredStopAtLevel=1` | Solo el compilador JIT C1; no se usa C2 |
| `-XX:+ExitOnOutOfMemoryError` | Sin heap, el proceso termina y Render lo reinicia, en lugar de seguir vivo respondiendo errores |

### Mediciones

Imagen de producción contra un PostgreSQL 16 vacío (aplica las 39 migraciones), con
`--memory=512m` y `--cpus=0.5`. Con `--cpus=0.1` la API no arrancó en 400 s: Docker aplica la
cuota de CPU de forma más estricta que Render, donde el arranque en frío medido fue de 100 s.
Por eso los tiempos sirven para comparar configuraciones, no como el valor de producción.

| Configuración | Arranque | Heap máximo | Heap usado | Fuera del heap | Memoria del contenedor |
|---|---|---|---|---|---|
| Por defecto | 75 s | 124 MiB | 78 MiB | 149 MiB | 326 MiB |
| `MaxRAMPercentage=50` | 77 s | 248 MiB | 85 MiB | 149 MiB | 341 MiB |
| `MaxRAMPercentage=50` + `TieredStopAtLevel=1` | **35 s** | 248 MiB | 79 MiB | 135 MiB | **291 MiB** |

Latencia media de `GET /v3/api-docs` (serialización de un documento grande, solo CPU), con la
API recién arrancada:

| Configuración | Primeras 20 | 300 siguientes | 100 siguientes | Memoria al final |
|---|---|---|---|---|
| C1 + C2 (por defecto) | 683 ms | 34 ms | **16 ms** | 368 MiB |
| Solo C1 | **296 ms** | **24 ms** | 19 ms | **316 MiB** |

Con poca CPU, C2 compite con las peticiones mientras compila: la API tarda más en arrancar y
responde más lento durante los primeros minutos. Solo cuando termina de compilar gana, por un
19 %. Para un MVP con poco tráfico y 0,1 CPU, importan más el arranque y los primeros minutos.

En producción, el log de arranque de Render muestra `Picked up JAVA_TOOL_OPTIONS` con las tres
opciones, y el panel *Heap usado* de Grafana Cloud pasa de un máximo de 124 a 248 MiB desde el
despliegue, con un uso cerca de 84 MiB (capturas en
[`evidencias/f4-contenedores/`](evidencias/f4-contenedores/)).

### Por qué 50 % y no 75 %

Fuera del heap la JVM ocupa unos 135 a 150 MiB (metaspace, code cache, hilos). Con el 75 % el
heap podría llegar a 384 MiB y el total superaría los 512 MB: el sistema mataría el proceso sin
que la JVM alcance a lanzar un `OutOfMemoryError`. Con el 50 %, el peor caso queda en unos
450 MiB.

### Cambiar las opciones sin reconstruir

Una variable de entorno `JAVA_TOOL_OPTIONS` en Render (*Environment*) o en `docker-compose.yml`
reemplaza la del `Dockerfile` completa, así que hay que repetir las tres opciones. Al arrancar,
la JVM escribe en el log `Picked up JAVA_TOOL_OPTIONS: ...` con las que tomó.

Si el plan de Render crece (más memoria o CPU), conviene volver a medir: con 1 CPU completa o
más, C2 deja de competir y vale la pena recuperarlo.

## Docker Compose

| Servicio | Perfil | Qué es |
|---|---|---|
| `db` | (siempre) | PostgreSQL 16 con volumen `pg_data` y *healthcheck* `pg_isready` |
| `api` | (siempre) | La imagen del `Dockerfile`, con **512 MB de límite**, como en Render; arranca cuando `db` está sana |
| `prometheus` | `observabilidad` | Lee `/actuator/prometheus` cada 15 s; solo en `127.0.0.1:9090` |
| `grafana` | `observabilidad` | Dashboard y datasource provisionados; solo en `127.0.0.1:3000` |

| Comando | Levanta |
|---|---|
| `docker compose up --build` | Base de datos y API |
| `docker compose up db` | Solo la base, para correr la API desde el IDE |
| `docker compose --profile observabilidad up -d --build` | Todo, más Prometheus y Grafana ([`observabilidad.md`](observabilidad.md)) |
| `docker compose down` | Detiene todo y conserva los datos |
| `docker compose down -v` | Detiene todo y **borra** los volúmenes (base, Prometheus, Grafana) |

Las variables salen de `.env` (plantilla en `.env.example`, nunca se versiona).

## Orquestación en producción

Render cumple el papel de orquestador para una sola instancia:

| Función | Cómo la cumple Render |
|---|---|
| Construir | Construye la imagen desde el `Dockerfile` cuando el job `desplegar` llama al deploy hook ([`ci-cd.md`](ci-cd.md)) |
| Desplegar sin cortes | Arranca la versión nueva y solo le pasa tráfico cuando `/actuator/health` responde; después apaga la anterior |
| Recuperarse | Reinicia el contenedor si el proceso termina (por ejemplo, por `ExitOnOutOfMemoryError`) |
| Configurar | Variables de entorno y secretos en *Environment*; nada se hornea en la imagen |
| Exponer | HTTPS con certificado gestionado, detrás de Cloudflare |

Límite del plan gratuito: el servicio se suspende tras 15 minutos sin tráfico. El scrape de
Grafana Cloud cada minuto lo mantiene activo ([`observabilidad.md`](observabilidad.md)).

## Por qué no Kubernetes

Kubernetes resuelve problemas que este sistema no tiene todavía, y su costo sería mayor que la
aplicación misma.

| Lo que aporta Kubernetes | Situación de este proyecto |
|---|---|
| Varias réplicas y autoescalado | Una sola instancia basta para la carga del MVP. Además, el límite de intentos de login (H-03) vive en la memoria del proceso: con varias réplicas cada una contaría por separado |
| Recuperación ante caídas y despliegues sin corte | Render ya lo hace (tabla anterior) |
| Orquestar muchos servicios | Es un monolito modular: un contenedor más la base gestionada en Supabase |
| Portabilidad entre nubes | La imagen Docker ya es portable; Compose la reproduce en cualquier máquina |
| — | Un clúster necesita plano de control, nodos, ingress, gestión de secretos y certificados. No hay un plan gratuito comparable al de Render, y operarlo es trabajo que el equipo no dedicaría al producto |

Cuándo revisarlo: si hace falta más de una instancia. Antes de eso hay que llevar el límite de
intentos de login a un almacén compartido (por ejemplo Redis), y para entonces un servicio
gestionado con varias instancias, como un plan pago de Render, sigue siendo más simple que un
clúster.
