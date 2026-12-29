package com.houseofthemaster.api.ficha;

import org.springframework.boot.test.context.SpringBootTest;

/** Casos de persistência da ficha no H2. A mesma bateria roda no Postgres em MigrationsPostgresTest. */
@SpringBootTest
class FichaPersistenciaTest extends FichaPersistenciaCasos {

    @Override
    protected String parametroJson() {
        return "?1 format json";
    }
}
