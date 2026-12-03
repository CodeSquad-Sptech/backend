package br.com.code_squad;
import org.apache.commons.dbcp2.BasicDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

public class ConexaoBanco {

    private final JdbcTemplate jdbcTemplate;
    private final BasicDataSource basicDataSource;

    public ConexaoBanco() {
        BasicDataSource basicDataSource = new BasicDataSource();
        basicDataSource.setUrl(System.getenv().getOrDefault(
                "DB_URL",
                "jdbc:mysql://localhost:3306/evolua?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_unicode_ci"
        ));
        basicDataSource.setUsername(System.getenv().getOrDefault("DB_USER", "root"));
        basicDataSource.setPassword(System.getenv().getOrDefault("DB_PASSWORD", "urubu100"));

        this.basicDataSource = basicDataSource;
        this.jdbcTemplate = new JdbcTemplate(basicDataSource);
    }

    public BasicDataSource getBasicDataSource() {
        return basicDataSource;
    }

    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }

}
