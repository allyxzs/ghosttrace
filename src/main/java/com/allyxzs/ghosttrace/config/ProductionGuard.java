package com.allyxzs.ghosttrace.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Trava de segurança para o perfil "prod": impede o serviço de subir com as
 * conveniências de desenvolvimento (credencial padrão do banco). As demais
 * credenciais já são obrigatórias por não terem valor padrão no
 * application-prod.yml — a ausência da variável aborta o startup naturalmente.
 */
@Component
@org.springframework.context.annotation.Profile("prod")
public class ProductionGuard {

    private static final Logger log = LoggerFactory.getLogger(ProductionGuard.class);
    private static final String DEV_DB_PASSWORD = "ghosttrace";

    private final Environment environment;

    public ProductionGuard(Environment environment) {
        this.environment = environment;
    }

    // @PostConstruct: aborta durante a subida do contexto, antes de o
    // servidor web aceitar requisições (ApplicationRunner rodaria depois).
    @PostConstruct
    public void verify() {
        String password = environment.getProperty("spring.datasource.password");
        if (DEV_DB_PASSWORD.equals(password)) {
            log.error("event=startup_aborted reason=dev_default_db_password_in_production");
            throw new IllegalStateException(
                    "Perfil 'prod' exige DB_PASSWORD definido via variável de ambiente "
                            + "(credencial padrão de desenvolvimento não é aceita).");
        }
        if (password == null || password.isBlank()) {
            log.error("event=startup_aborted reason=missing_db_password");
            throw new IllegalStateException("Perfil 'prod' exige DB_PASSWORD definido.");
        }
        String brokers = environment.getProperty("ghosttrace.kafka.bootstrap-servers");
        if (brokers == null || brokers.isBlank()) {
            log.error("event=startup_aborted reason=missing_kafka_bootstrap");
            throw new IllegalStateException("Perfil 'prod' exige KAFKA_BOOTSTRAP_SERVERS definido.");
        }
    }
}
