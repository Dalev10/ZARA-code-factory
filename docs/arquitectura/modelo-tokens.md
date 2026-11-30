# Modelo de tokens

Cómo se autentica una petición en `supply-chain-mvp` y qué protege cada token. Diagrama de
secuencia: [`uml-secuencia-tokens.puml`](uml-secuencia-tokens.puml).

## Los tres tokens

| Token | Formato | Vida | Dónde viaja | Dónde se guarda en el servidor |
|---|---|---|---|---|
| Access | JWT HS256 | 15 min (`JWT_ACCESS_TOKEN_TTL_MINUTOS`) | `Authorization: Bearer` | No se guarda; solo su `jti` si se revoca |
| Refresh | 256 bits aleatorios, opaco | 7 días (`JWT_REFRESH_TOKEN_TTL_DIAS`) | Cookie `refresh_token`: `HttpOnly`, `Secure`, `SameSite=None`, `path=/api/v1/auth` | Hash SHA-256 en `refresh_token`, con su familia |
| Desafío MFA | JWT HS256, `typ=mfa_challenge` | 5 min | Cuerpo de `/auth/login` → `/auth/login/mfa` | No se guarda |

## Claims del access token

| Claim | Valor | Para qué |
|---|---|---|
| `sub` | id del usuario | Identificar al usuario; sus scopes y su estado se leen de la base en cada petición |
| `jti` | UUID aleatorio | Revocarlo antes de que venza (logout) |
| `iss` | `supply-chain-mvp` | Rechazar un JWT de otro sistema que comparta la clave |
| `aud` | `supply-chain-mvp-api` | Rechazar un JWT emitido para otro destinatario |
| `typ` | `access` | Que un token de desafío MFA no sirva como access token |
| `iat`, `exp` | emisión y vencimiento | Vida de 15 minutos |

No lleva datos personales ni permisos. El JWT se puede leer en base64 sin la clave, y el
email ya viaja en la respuesta del login. Los scopes no se copian al token porque se leen de la
base: quitarle un permiso a un rol aplica en la siguiente petición.

## Validación en cada petición

`JwtAuthenticationFilter` acepta el token solo si cumple todo esto:

1. la firma es válida y no ha vencido;
2. `iss`, `aud` y `typ` son los del sistema;
3. trae `jti` y no está revocado;
4. el usuario existe y está `ACTIVO`.

Si falla cualquiera, la petición sigue anónima y una ruta protegida responde 401, el mismo para
todos los motivos.

## Revocación

| Evento | Efecto |
|---|---|
| Logout | Revoca el refresh de la cookie y, si llega `Authorization`, el access por su `jti` |
| Reuso de un refresh ya rotado | Revoca toda la familia: se asume robo |
| Desactivar un usuario | Revoca sus refresh; sus access dejan de aceptarse por el punto 4 de la validación |
| Quitar un scope | Aplica en la siguiente petición; no hace falta revocar nada |

La tabla `access_token_revocado` guarda solo `jti` y `expira_en`. Pasado el vencimiento el
filtro ya rechaza el token por `exp`, así que cada revocación borra las filas vencidas y la tabla
nunca crece más allá de los logouts de los últimos 15 minutos.

## Endpoints públicos

| Defensa | Endpoints | Detalle |
|---|---|---|
| Límite por IP (H-03) | `/auth/login`, `/auth/login/mfa` | 20 por minuto sumados (`LOGIN_INTENTOS_POR_MINUTO`); 429 con `Retry-After`. IP desde `True-Client-IP` (`IP_CLIENTE_CABECERA`) |
| Bloqueo progresivo por cuenta | `/auth/login`, `/auth/login/mfa` | 1, 5, 15 y 60 minutos tras 3, 5, 7 y 10 fallos |
| Origen autorizado (H-04) | `/auth/refresh`, `/auth/logout` | CORS rechaza con 403 un `Origin` fuera de `CORS_ALLOWED_ORIGINS`, antes del controlador |

## Decisiones

- **HS256 y no RS256.** Un solo servicio emite y valida los tokens, así que no hace falta
  publicar una clave pública. Pasar a RS256 tendría sentido si otro servicio necesitara
  validarlos.
- **Revocación por lista y no por sesión única.** DigitalBank guarda una sesión por usuario e
  invalida las anteriores. Aquí una persona puede tener sesiones abiertas en varios dispositivos,
  y la lista solo cuesta una consulta por clave primaria en cada petición.
- **Sin cabecera propia contra CSRF.** El `Origin` del navegador ya cumple esa función sin
  cambiar el frontend (ver H-04 en [`owasp-top10-2025.md`](owasp-top10-2025.md)).
- **Contador en memoria.** El límite por IP vale con una instancia (Render Free). Con varias
  instancias habría que llevarlo a un almacén compartido.
- **El token de scrape de métricas es aparte.** El token estático de Prometheus (`METRICS_TOKEN`,
  F3) no es un JWT de usuario, no vence ni se renueva, y solo sirve para
  `GET /actuator/prometheus`.
