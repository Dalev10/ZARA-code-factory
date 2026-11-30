package com.codefactory.supplychain.shared.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Límite de intentos por IP en los endpoints públicos de inicio de sesión (H-03). El bloqueo
 * progresivo es por cuenta; esto frena además probar una contraseña contra muchas cuentas y
 * bloquear cuentas ajenas a propósito. /login y /login/mfa suman en el mismo contador, por
 * ventanas fijas de un minuto; al superarlo responde 429 con Retry-After.
 *
 * shortcut: contador en memoria, válido con una sola instancia (Render Free); con varias
 * instancias pasar a un almacén compartido (Bucket4j con Redis o Postgres).
 *
 * Componentes transversales de tipo 'security', compartidos por todos los módulos.
 */
@Component
public class LimiteIntentosLoginFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger("seguridad");
    private static final Set<String> RUTAS = Set.of("/api/v1/auth/login", "/api/v1/auth/login/mfa");
    private static final int MAXIMO_IPS_EN_MEMORIA = 10_000;
    private static final String CUERPO = "{\"mensaje\":\"Demasiados intentos de inicio de sesión desde esta "
            + "dirección; intente de nuevo en un minuto\"}";

    private final int intentosPorMinuto;
    private final String cabeceraIpCliente;
    private final Clock reloj;
    private final ConcurrentHashMap<String, Ventana> ventanas = new ConcurrentHashMap<>();
    // Se crea con el bean para que la serie exista en 0 desde el arranque; si no, increase() pierde el primer evento.
    private final Counter limitados = Metrics.counter("supplychain.seguridad.login.limitados");

    public LimiteIntentosLoginFilter(@Value("${app.security.login.intentos-por-minuto}") int intentosPorMinuto,
                                     @Value("${app.security.login.cabecera-ip-cliente}") String cabeceraIpCliente,
                                     Clock reloj) {
        this.intentosPorMinuto = intentosPorMinuto;
        this.cabeceraIpCliente = cabeceraIpCliente;
        this.reloj = reloj;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod()) || !RUTAS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long ahora = reloj.millis();
        long minuto = ahora / 60_000;
        if (ventanas.size() > MAXIMO_IPS_EN_MEMORIA) {
            ventanas.values().removeIf(ventana -> ventana.minuto() < minuto);
        }
        String ip = ipCliente(request);
        Ventana ventana = ventanas.merge(ip, new Ventana(minuto, 1), Ventana::sumar);
        if (ventana.intentos() <= intentosPorMinuto) {
            chain.doFilter(request, response);
            return;
        }
        limitados.increment();
        if (ventana.intentos() == intentosPorMinuto + 1) {
            LOG.warn("Límite de intentos de inicio de sesión superado: ip={}", ip);
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(60 - (ahora / 1000) % 60));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(CUERPO);
    }

    // shortcut: confía en la cabecera que pone el proxy (Cloudflare delante de Render la sobrescribe);
    // sin ese proxy un cliente podría falsificarla, así que fuera de Render se usa la IP de la conexión.
    private String ipCliente(HttpServletRequest request) {
        String valor = cabeceraIpCliente.isBlank() ? null : request.getHeader(cabeceraIpCliente);
        return valor == null || valor.isBlank() ? request.getRemoteAddr() : valor.split(",")[0].trim();
    }

    private record Ventana(long minuto, int intentos) {

        Ventana sumar(Ventana nueva) {
            return minuto == nueva.minuto ? new Ventana(minuto, intentos + 1) : nueva;
        }
    }
}
