
package br.com.code_squad.classes.repository;

import org.springframework.jdbc.core.JdbcTemplate;

public class LogRepository {

    private final JdbcTemplate jdbcTemplate;

    public LogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void inserir(Integer idUsuario, String nivel, String mensagem) {
        String sql = """
                INSERT INTO logs (empresa, funcionario, nivel, mensagem, dataHora)
                SELECT 'Evolua', nome, ?, ?, CURRENT_TIMESTAMP
                FROM usuario
                WHERE idUsuario = ?
                """;

        jdbcTemplate.update(sql, nivel, mensagem, idUsuario);
    }
}
