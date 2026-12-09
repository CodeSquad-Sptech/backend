package br.com.code_squad.classes.repository.importacao.concluintes;

import br.com.code_squad.classes.model.importacao.concluintes.InfoConcluintes;
import br.com.code_squad.classes.model.importacao.matriculas.InfoMatriculas;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;

public class InfoConcluintesRepository {
    private final JdbcTemplate jdbcTemplate;

    public InfoConcluintesRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Integer inserir(InfoConcluintes infoConcluintes) {

        String sql = """
            INSERT INTO info_concluintes
            (fkInfoCurso)
            VALUES (?)
            """;

        KeyHolder keyHolder = new GeneratedKeyHolder();

        jdbcTemplate.update(conexao -> {
            PreparedStatement comando = conexao.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS
            );


            comando.setObject(1, infoConcluintes.getFk());

            return comando;
        }, keyHolder);

        Number idGerado = keyHolder.getKey();

        if (idGerado == null) {
            throw new IllegalStateException(
                    "Não foi possível recuperar o ID de InfoMatriculas."
            );
        }

        infoConcluintes.setId(idGerado.intValue());

        return infoConcluintes.getId();
    }
}
