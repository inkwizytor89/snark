package org.enoch.snark.instance.si.module;

import org.enoch.snark.SnarkApplication;
import org.enoch.snark.db.DataSourceConfig;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.UUID;

@Configuration
@Profile("system-test")
@EnableAutoConfiguration
@AutoConfigurationPackage(basePackages = "org.enoch.snark")
@ComponentScan(basePackages = "org.enoch.snark", excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE, classes = {SnarkApplication.class, DataSourceConfig.class}))
class SystemTestApplication {
    @Bean
    DataSource dataSource() {
        return new DriverManagerDataSource(
                "jdbc:h2:mem:snark_" + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @Bean
    HibernatePropertiesCustomizer testCatalogNaming() {
        return properties -> properties.put("hibernate.physical_naming_strategy",
                new CamelCaseToUnderscoresNamingStrategy() {
                    @Override
                    public Identifier toPhysicalCatalogName(Identifier name, JdbcEnvironment environment) {
                        return null;
                    }
                });
    }
}
