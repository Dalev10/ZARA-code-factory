# Observabilidad

La API publica sus métricas en formato Prometheus en `GET /actuator/prometheus`. En local las
lee un Prometheus propio y se ven en Grafana; en producción las lee Grafana Cloud.

```
            local                                     producción
 ┌───────────┐  scrape 15 s  ┌────────────┐   ┌──────────────┐  scrape  ┌───────────────┐
 │ api:8080  │ ◄──────────── │ Prometheus │   │ Render (API) │ ◄─────── │ Grafana Cloud │
 └───────────┘  Bearer token └─────┬──────┘   └──────────────┘  Bearer  └───────────────┘
                                   ▼
                              ┌─────────┐
                              │ Grafana │  dashboard y datasource provisionados
                              └─────────┘
```

## Acceso al endpoint

`/actuator/prometheus` tiene su propia cadena de seguridad (`MetricasSecurityConfig`):

- exige `Authorization: Bearer <METRICS_TOKEN>`, comparado en tiempo constante;
- sin `METRICS_TOKEN` configurado responde siempre 401;
- el token no es un JWT de usuario: no vence, no abre ningún endpoint de la API y solo
  admite GET.

Generarlo con `openssl rand -base64 32`. Va en `.env` (local) y en las variables de entorno
de Render (producción). No se escribe en ningún archivo del repositorio.

## Métricas

Además de las de Spring Boot (HTTP, JVM, pool Hikari, Tomcat), la API publica estas, todas
con la etiqueta `application="supply-chain-mvp"`:

| Métrica | Tipo | Qué cuenta |
|---|---|---|
| `supplychain_ventas_transacciones_total` | contador | Ventas registradas; una repetición idempotente no suma |
| `supplychain_ventas_unidades_total` | contador | Unidades vendidas |
| `supplychain_demanda_no_satisfecha_total` | contador | Solicitudes de clientes que no encontraron stock |
| `supplychain_quiebres_abiertos_total` | contador | Quiebres de stock que se abren al llegar a 0 el almacén |
| `supplychain_quiebres_activos` | gauge | Quiebres abiertos ahora (consulta a la base en cada scrape) |
| `supplychain_traspasos_total{tipo}` | contador | Traspasos Bodega → Almacén, `automatico` o `manual` |
| `supplychain_seguridad_login_fallidos_total{motivo}` | contador | `password`, `segundo_factor`, `cuenta_bloqueada`, `email_no_registrado` |
| `supplychain_seguridad_cuentas_bloqueadas_total` | contador | Bloqueos progresivos de cuenta |
| `supplychain_seguridad_login_limitados_total` | contador | Peticiones rechazadas con 429 por el límite por IP (H-03) |

Los contadores se crean en 0 al arrancar. Si no, la serie aparecería con el primer evento y
`increase()` no lo contaría.

La latencia HTTP usa buckets fijos (50 ms a 10 s) y no el histograma completo de Micrometer,
para no superar el límite de series del plan gratuito de Grafana Cloud.

## Uso local

Requiere `METRICS_TOKEN` en `.env`. `GRAFANA_ADMIN_PASSWORD` es opcional: sin ella la
contraseña es `admin` y Grafana pide cambiarla en el primer ingreso.

```bash
docker compose --profile observabilidad up -d --build
```

| Servicio | URL | |
|---|---|---|
| Grafana | http://127.0.0.1:3000 | El dashboard *Supply Chain MVP* abre por defecto |
| Prometheus | http://127.0.0.1:9090 | *Status → Targets* debe mostrar `supply-chain-mvp` en `UP`; *Alerts* muestra las reglas |

Los dos solo escuchan en `127.0.0.1`. Sin el perfil, `docker compose up` levanta solo la base
y la API, como antes.

| Archivo | Contenido |
|---|---|
| `observabilidad/prometheus/prometheus.yml` | Scrape de `api:8080` cada 15 s; el token llega como secreto de compose |
| `observabilidad/prometheus/alertas.yml` | 9 reglas: servicio, seguridad y negocio |
| `observabilidad/grafana/provisioning/` | Datasource Prometheus y proveedor de dashboards |
| `observabilidad/grafana/dashboards/supply-chain-mvp.json` | El dashboard |

### Dashboard

| Fila | Paneles |
|---|---|
| Servicio | Disponibilidad, peticiones por segundo, % de 5xx, p95; peticiones por estado; las 5 operaciones más lentas |
| JVM y base de datos | Heap, pausas de GC, conexiones Hikari (activas, libres, esperando) |
| Negocio | Quiebres activos, ventas, unidades y demanda no satisfecha del día; tendencias por hora de ventas, quiebres y traspasos |
| Seguridad | Logins fallidos por motivo, cuentas bloqueadas, peticiones limitadas, respuestas 401 y 403 |

### Alertas

| Regla | Condición |
|---|---|
| `ApiSinResponder` | El scrape falla durante 2 min |
| `ErroresDelServidor` | Más del 5 % de respuestas 5xx durante 5 min |
| `LatenciaAlta` | p95 de `/api` mayor a 1 s durante 10 min |
| `ConexionesDeBaseAgotadas` | Peticiones esperando conexión de Hikari durante 5 min |
| `MemoriaHeapAlta` | Heap por encima del 90 % durante 10 min |
| `PosibleFuerzaBruta` | Más de 20 logins fallidos en 5 min |
| `LimiteDeIntentosActivado` | Alguna petición limitada por IP en 5 min |
| `CuentasBloqueadas` | Más de 3 bloqueos en 15 min |
| `QuiebresEnAumento` | Más de 10 quiebres netos nuevos en 1 h |

En local las alertas se ven en Prometheus y en Grafana, pero no notifican porque no hay
Alertmanager. Las notificaciones se configuran en Grafana Cloud.

## Producción con Grafana Cloud

La cuenta y la configuración del stack las hace el equipo; estos pasos no requieren cambios de
código.

1. **Token en Render.** Generar un `METRICS_TOKEN` distinto del local y agregarlo en Render →
   *supplychain-api* → *Environment*. Redesplegar. Comprobar que
   `curl -i https://<servicio>.onrender.com/actuator/prometheus` responde 401 y que con
   `-H "Authorization: Bearer <token>"` responde 200.
2. **Stack de Grafana Cloud.** Crear una cuenta gratuita en grafana.com y un stack.
3. **Scrape job.** *Connections → Add new connection → Metrics Endpoint*:
   - URL: `https://<servicio>.onrender.com/actuator/prometheus`;
   - autenticación: **Bearer**, pegando solo el token, sin el prefijo `Bearer`;
   - intervalo: 1 minuto. Render suspende el servicio tras 15 minutos sin tráfico, así que
     el scrape también lo mantiene despierto: unas 720 de las 750 horas gratuitas del mes.
   - *Test connection* y guardar.
4. **Dashboard.** *Dashboards → New → Import*, subir
   `observabilidad/grafana/dashboards/supply-chain-mvp.json` y elegir el datasource de
   Prometheus del stack (`grafanacloud-<stack>-prom`).
5. **Alertas.** *Alerting → Alert rules → New alert rule*, una por cada regla de
   `alertas.yml`, con la consulta de su `expr`. *Alerting → Contact points*: agregar el correo
   del equipo. *Notification policies*: enviar `severidad=critica` y `alta` a ese contacto.

Si el scrape job no aceptara Bearer, el plan B es autenticación Basic: `MetricasSecurityConfig`
tendría que aceptar también `Authorization: Basic`.
