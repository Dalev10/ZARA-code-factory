package com.codefactory.supplychain.identity.application.service;

import com.codefactory.supplychain.identity.domain.model.Usuario;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;

/**
 * Eventos de autenticación que permiten detectar fuerza bruta (OWASP A09). Van a un logger
 * propio, "seguridad", para filtrarlos o alertar sobre ellos sin el resto del log. La cuenta
 * se identifica por su id: nunca se registran contraseñas, códigos ni el email intentado.
 *
 * Cada evento también suma a un contador de Micrometer (supplychain_seguridad_*), para graficarlo
 * y alertar en Grafana sin depender de la retención del log.
 *
 * Módulo: identity — Gestión de usuarios y autenticación (transversal, no forma parte del ERD de negocio)
 */
final class RegistroSeguridad {

    private static final Logger LOG = LoggerFactory.getLogger("seguridad");
    private static final String FALLIDOS = "supplychain.seguridad.login.fallidos";
    private static final List<String> MOTIVOS =
            List.of("password", "segundo_factor", "cuenta_bloqueada", "email_no_registrado");

    private RegistroSeguridad() {
    }

    /**
     * Crea los contadores en 0. Lo llama LoginService al construirse: sin esto la serie aparece
     * con el primer evento y increase() de Prometheus no lo cuenta.
     */
    static void registrarContadores() {
        MOTIVOS.forEach(RegistroSeguridad::fallidos);
        bloqueadas();
    }

    /** {@code cuenta} es la ya actualizada por {@link Usuario#registrarIntentoFallido}. */
    static void intentoFallido(Usuario cuenta, String factor, Instant ahora) {
        contarFallido("contraseña".equals(factor) ? "password" : "segundo_factor");
        if (cuenta.estaBloqueadoTemporalmente(ahora)) {
            bloqueadas().increment();
            LOG.warn("Cuenta {} bloqueada hasta {} tras {} intentos fallidos ({})",
                    cuenta.getId(), cuenta.getBloqueadoHasta(), cuenta.getIntentosFallidos(), factor);
        } else {
            LOG.warn("Intento fallido ({}) en la cuenta {}: {} consecutivos",
                    factor, cuenta.getId(), cuenta.getIntentosFallidos());
        }
    }

    static void rechazoPorBloqueo(Usuario cuenta) {
        contarFallido("cuenta_bloqueada");
        LOG.warn("Inicio de sesión rechazado: la cuenta {} está bloqueada hasta {}",
                cuenta.getId(), cuenta.getBloqueadoHasta());
    }

    static void emailNoRegistrado() {
        contarFallido("email_no_registrado");
        LOG.warn("Intento de inicio de sesión con un email no registrado");
    }

    private static void contarFallido(String motivo) {
        fallidos(motivo).increment();
    }

    private static Counter fallidos(String motivo) {
        return Metrics.counter(FALLIDOS, "motivo", motivo);
    }

    private static Counter bloqueadas() {
        return Metrics.counter("supplychain.seguridad.cuentas.bloqueadas");
    }
}
