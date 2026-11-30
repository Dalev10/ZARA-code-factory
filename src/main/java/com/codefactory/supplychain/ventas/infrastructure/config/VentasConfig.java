package com.codefactory.supplychain.ventas.infrastructure.config;

import com.codefactory.supplychain.ventas.infrastructure.adapter.out.persistence.repository.VentanaQuiebreJpaRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Reloj inyectable (servicios deterministas en pruebas) y métricas propias del módulo. */
@Configuration
public class VentasConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock relojDelSistema() {
        return Clock.systemUTC();
    }

    /** Se consulta en cada scrape de Prometheus: los quiebres abiertos ahora, en toda la red. */
    @Bean
    public MeterBinder quiebresActivos(VentanaQuiebreJpaRepository ventanas) {
        return registro -> Gauge.builder("supplychain.quiebres.activos", ventanas,
                        VentanaQuiebreJpaRepository::countByFechaFinIsNull)
                .description("Ventanas de quiebre abiertas: variante sin stock en el almacén de una tienda")
                .register(registro);
    }
}
