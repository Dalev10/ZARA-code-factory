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

La cuenta y la configuración las hace el equipo; no requieren cambios de código. Plan gratuito:
10 000 series activas, 14 días de retención, 3 usuarios y hasta 500 reglas de alerta.

### 1. Token en Render

El endpoint existe solo cuando F3 llega a `main`. Por eso el token se guarda antes y entra con
ese despliegue.

1. Generar el token en la máquina propia: `openssl rand -base64 32`. Guardarlo en el gestor
   de contraseñas del equipo; no se pega en chats ni en el repositorio. Si alguien levanta el
   stack local (`--profile observabilidad`), usa en su `.env` un token distinto: el de
   producción no sale de Render, Grafana Cloud y el gestor.
2. Render → servicio *supplychain-api* → **Environment** (panel izquierdo) → **Edit** →
   **Add variable**. *Key*: `METRICS_TOKEN`; *Value*: el token.
3. Guardar con **Save only**: queda para el próximo despliegue, que hará el job `desplegar`
   cuando F3 llegue a `main`. Si F3 ya está en producción, usar **Save and deploy**, que
   redespliega el build actual con la variable nueva. *Restart service* no aplica variables
   nuevas.
4. Comprobar, después del despliegue:

   ```bash
   URL=https://<servicio>.onrender.com/actuator/prometheus
   curl -s -o /dev/null -w '%{http_code}\n' --max-time 180 "$URL"          # 401
   read -rs METRICS_TOKEN                                                   # pegar el token; no queda en el historial
   curl -s --max-time 180 -H "Authorization: Bearer $METRICS_TOKEN" "$URL" | grep -m3 '^supplychain_'
   ```

   `--max-time 180` cubre el arranque en frío de Render, que puede tardar más de un minuto
   (medido: 100 s). El 401 de la primera línea no prueba que F3 esté desplegado: el build
   anterior también responde 401 en esa ruta. La prueba es la segunda petición.

### 2. Stack de Grafana Cloud

En grafana.com → *Create free account*. El registro crea el stack sin preguntarlo aparte: al
terminar, el navegador queda en `https://<stack>.grafana.net`, que es la URL del stack. La
tarjeta del stack, con su región, está en el portal de la cuenta (grafana.com → *My Account*).
El plan gratuito admite un solo stack y la región no se cambia después; no afecta el
funcionamiento, solo la latencia del scrape. La cuenta arranca con una prueba de 14 días del
plan Pro y luego pasa al gratuito; todo lo de esta guía cabe en el gratuito.

Al resto del equipo se lo invita con **Invite**, arriba a la derecha del stack.

### 3. Scrape job

En el stack: **Connections** → **Add new connection** → buscar `Metrics Endpoint` → mosaico
**Metrics Endpoint** → pestaña **Configuration details**:

| Campo | Valor |
|---|---|
| Nombre | `supply-chain-mvp`, **exactamente**: se convierte en la etiqueta `scrape_job`, que usan el dashboard y la alerta `ApiSinResponder` |
| URL | `https://<servicio>.onrender.com/actuator/prometheus` (HTTPS público, sin redirecciones) |
| Intervalo | 1 minuto (el valor por defecto) |
| Autenticación | **Bearer**, pegando solo el token, sin el prefijo `Bearer` |

**Test Connection** y, si responde bien, **Save Scrape Job** (queda deshabilitado mientras la
prueba falle); el scrape empieza de inmediato. La prueba espera mucho menos que un arranque en
frío de Render: si dice *"did not return a valid response within the expected timeout"*,
despertar antes el servicio abriendo `https://<servicio>.onrender.com/actuator/health` hasta
ver `{"status":"UP"}`, y repetir. Con scrape cada minuto, Render no llega a suspender el
servicio (lo hace tras 15 minutos sin tráfico): unas 720 de las 750 horas gratuitas del mes.

La integración no se comporta como un Prometheus propio:

- **no genera `up`**: el resultado de cada scrape está en
  `metrics_endpoint_export_response_success`, 1 o 0, con el código HTTP en `status_code`;
- **la etiqueta `job` no es el nombre del job**, sino
  `integrations/metrics_endpoint/<id>-metrics-endpoint-supply-chain-mvp`; el nombre va en
  `scrape_job`. No agrega `instance`.

Por eso el dashboard y las alertas filtran por `scrape_job` (o no filtran: solo esta API
publica esas métricas en el stack).

Para comprobarlo: **Explore** → datasource `grafanacloud-<stack>-prom` → modo **Code**,
*Options → Type* **Instant**:

| Consulta | Resultado esperado |
|---|---|
| `metrics_endpoint_export_response_success{scrape_job="supply-chain-mvp"}` | 1, con `status_code="200"`. Con 0, `status_code` dice la causa: `401` token distinto del de Render, `5xx` Render caído o arrancando |
| `count({scrape_job="supply-chain-mvp"})` | Número de series: unas 300, muy por debajo de 10 000 |
| `count by (job, scrape_job, instance) ({application="supply-chain-mvp"})` | Las etiquetas que agregó la integración; `application` la pone la API, así que no depende de ellas |

### 4. Dashboard

**Dashboards** → **New** → **Import dashboard** → subir
`observabilidad/grafana/dashboards/supply-chain-mvp.json` → elegir carpeta → **Import**. En el
selector **Datasource** de arriba del dashboard, elegir `grafanacloud-<stack>-prom` y guardar
el dashboard para que lo recuerde.

### 5. Alertas

Primero el destino. **Alerts & IRM → Alerting → Notification configuration**:

1. Pestaña **Contact points** → **+ New contact point**. Nombre `equipo-supply-chain`,
   *Integration* **Email**, *Addresses* con los correos del equipo → **Save contact point**.
   Con **Test** se envía una notificación de prueba.
2. Pestaña **Notification policies** → en la política por defecto, **+ New child policy**.
   *Matching labels*: `severidad` `=~` `critica|alta`. *Contact point*:
   `equipo-supply-chain` → **Save policy**.

Después, una regla por cada fila. **Alerts & IRM → Alert rules → + New alert rule**:

- nombre de la tabla;
- consulta en modo **Code**, con el datasource `grafanacloud-<stack>-prom`, y la condición
  del umbral (`IS ABOVE` / `IS BELOW`);
- carpeta `Supply Chain MVP`;
- etiqueta `severidad`;
- grupo de evaluación `supply-chain-mvp` cada 1 minuto, con el *pending period* de la tabla;
- en *Configure no data and error handling*, **No data** → **Normal**;
- notificaciones en modo **Advanced** (por política); el resumen va en *Summary*;
- **Save rule**.

| Regla | Consulta | Condición | Pending | Severidad |
|---|---|---|---|---|
| ApiSinResponder | `min(metrics_endpoint_export_response_success{scrape_job="supply-chain-mvp"})` | IS BELOW 1 | 5m | critica |
| ErroresDelServidor | `sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count[5m]))` | IS ABOVE 0.05 | 5m | alta |
| LatenciaAlta | `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{uri=~"/api/.*"}[5m])))` | IS ABOVE 1 | 10m | media |
| ConexionesDeBaseAgotadas | `max(hikaricp_connections_pending)` | IS ABOVE 0 | 5m | alta |
| MemoriaHeapAlta | `sum(jvm_memory_used_bytes{area="heap"}) / sum(jvm_memory_max_bytes{area="heap"})` | IS ABOVE 0.9 | 10m | media |
| PosibleFuerzaBruta | `sum(increase(supplychain_seguridad_login_fallidos_total[5m]))` | IS ABOVE 20 | 0s | alta |
| LimiteDeIntentosActivado | `sum(increase(supplychain_seguridad_login_limitados_total[5m]))` | IS ABOVE 0 | 0s | media |
| CuentasBloqueadas | `sum(increase(supplychain_seguridad_cuentas_bloqueadas_total[15m]))` | IS ABOVE 3 | 0s | media |
| QuiebresEnAumento | `delta(sum(supplychain_quiebres_activos)[1h:])` | IS ABOVE 10 | 0s | media |

Son las mismas reglas de `alertas.yml`, con la comparación pasada a la condición. Las
diferencias están en `ApiSinResponder`:

- usa `metrics_endpoint_export_response_success` en lugar de `up`, que Grafana Cloud no tiene;
- su *No data* va en **Alerting**, no en *Normal*: si el scrape job se borra o deja de correr,
  la serie desaparece y eso también es "no se puede leer la API";
- se le da 5 minutos y no 2, para que un arranque en frío no la dispare. Las
de severidad `media` quedan visibles en *Alert rules* pero no envían correo; para recibirlas
también, agregar `media` a la política.

Si el scrape job no aceptara Bearer, el plan B es autenticación Basic: `MetricasSecurityConfig`
tendría que aceptar también `Authorization: Basic`.
