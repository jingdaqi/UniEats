package io.unieats.menu;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

@Component
class InitialCatalog implements ApplicationRunner {
    private final JdbcTemplate db;
    private final DataSource source;

    InitialCatalog(JdbcTemplate db, DataSource source) {
        this.db = db;
        this.source = source;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // The sentinel serializes first start across instances. The completion marker is written in this transaction.
        db.update("INSERT INTO menu_seed(seed_id) VALUES(0) ON DUPLICATE KEY UPDATE seed_id=0");
        db.queryForObject("SELECT seed_id FROM menu_seed WHERE seed_id=0 FOR UPDATE", Integer.class);
        if (db.queryForObject("SELECT COUNT(*) FROM menu_seed WHERE seed_id=1", Integer.class) > 0)
            return;
        var seed = new ResourceDatabasePopulator(new ClassPathResource("initial-catalog.sql"));
        seed.setSqlScriptEncoding("UTF-8");
        seed.execute(source);
        db.update("INSERT INTO menu_seed(seed_id) VALUES(1)");
    }
}
