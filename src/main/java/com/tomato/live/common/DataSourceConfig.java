package com.tomato.live.common;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * A small Hikari pool tuned for Neon's free tier: no idle connections kept (minimum-idle=0)
 * and no keepalive queries, so an idle app lets Neon scale to zero.
 */
@Configuration
public class DataSourceConfig {

    @Bean
    public DataSource dataSource(AppProperties props) {
        DatabaseUrl url = DatabaseUrl.parse(props.databaseUrl());
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url.jdbcUrl());
        if (url.username() != null) {
            config.setUsername(url.username());
        }
        if (url.password() != null) {
            config.setPassword(url.password());
        }
        config.setPoolName("tomato-db");
        config.setMaximumPoolSize(props.dbPoolSize());
        config.setMinimumIdle(0);
        config.setIdleTimeout(60_000);
        config.setKeepaliveTime(0);
        config.setMaxLifetime(10 * 60_000);
        config.setConnectionTimeout(10_000);
        config.setTransactionIsolation("TRANSACTION_READ_COMMITTED");
        config.addDataSourceProperty("reWriteBatchedInserts", "true");
        config.addDataSourceProperty("ApplicationName", "tomato-live");
        return new HikariDataSource(config);
    }
}
