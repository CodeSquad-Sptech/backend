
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
                SELECT 'Evolua', LEFT(nome, 45), ?, LEFT(?, 100), CURRENT_TIMESTAMP
                FROM usuario
                WHERE idUsuario = ?
                """;

        try {
            jdbcTemplate.update(sql, nivel, mensagem, idUsuario);
        } catch (org.springframework.dao.DataAccessException erro) {
            System.err.println("[LOG] Não foi possível salvar o histórico no MySQL: "
                    + erro.getClass().getSimpleName());
        }
    }
}
