package br.com.code_squad;

import br.com.code_squad.classes.dto.CursoImportadoDTO;
import br.com.code_squad.classes.model.infoArquivo.Importacao;
import br.com.code_squad.classes.repository.infoArquivo.ImportacaoRepository;
import br.com.code_squad.classes.repository.infoArquivo.InfoCursoRepository;
import br.com.code_squad.classes.repository.infoArquivo.concluintes.InfoConcluintesRepository;
import br.com.code_squad.classes.repository.infoArquivo.concluintes.quantidades.*;
import br.com.code_squad.classes.repository.infoArquivo.matriculas.InfoMatriculaRepository;
import br.com.code_squad.classes.repository.infoArquivo.matriculas.quantidades.*;
import br.com.code_squad.classes.service.DatetimeService;
import br.com.code_squad.classes.service.ImportacaoService;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

public class Main {

    public static void main(String[] args) {
        boolean sucesso = args.length == 0
                ? processarBucket()
                : processarArquivoLocal(args);

        if (!sucesso) {
            System.exit(1);
        }
    }

    private static boolean processarArquivoLocal(String[] args) {
        DatetimeService time = new DatetimeService();
        String nome = args[0];

        try {
            Path arquivo = Path.of(nome);
            logInfo("Importando: " + arquivo.getFileName(), time);
            List<CursoImportadoDTO> cursos = new LeituraDados().extrairCursos(arquivo);
            validarCursos(cursos);

            ConexaoBanco conexao = new ConexaoBanco();
            try {
                int idUsuario = args.length > 1
                        ? Integer.parseInt(args[1])
                        : buscarPrimeiroUsuario(conexao);
                ImportacaoService service =
                        criarImportacaoService(conexao);
                importarCursos(service, arquivo.getFileName().toString(), idUsuario, cursos);
                logInfo("Concluído: " + cursos.size() + " cursos", time);
                return true;
            } finally {
                fecharConexao(conexao, time);
            }
        } catch (Exception e) {
            registrarErro(nome, e, time);
            return false;
        }
    }

    private static boolean processarBucket() {
        DatetimeService time = new DatetimeService();
        try (ClienteS3 clienteS3 = new ClienteS3()) {
            List<S3Object> objetos = clienteS3.listarPlanilhas();
            if (objetos.isEmpty()) {
                return true;
            }

            ConexaoBanco conexao = new ConexaoBanco();
            int importacoesConcluidas = 0;
            try {
                ImportacaoService service = criarImportacaoService(conexao);
                for (S3Object objeto : objetos) {
                    String chave = objeto.key();
                    try {
                        logInfo("Importando: " + chave, time);
                        int idUsuario = buscarPrimeiroUsuario(conexao);
                        List<CursoImportadoDTO> cursos;
                        try (InputStream arquivo = clienteS3.abrirObjeto(chave)) {
                            cursos = new LeituraDados().extrairCursos(arquivo, chave);
                        }
                        validarCursos(cursos);

                        importarCursos(service, chave, idUsuario, cursos);
                        clienteS3.renomearObjetoComoAdicionado(chave);
                        logInfo("Concluído: " + cursos.size() + " cursos", time);
                        importacoesConcluidas++;
                    } catch (Exception e) {
                        registrarErro(chave, e, time);
                    }
                }
            } finally {
                fecharConexao(conexao, time);
            }
            return importacoesConcluidas > 0;
        } catch (Exception e) {
            registrarErro("S3", e, time);
            return false;
        }
    }

    private static void validarCursos(List<CursoImportadoDTO> cursos) {
        if (cursos.isEmpty()) {
            throw new IllegalArgumentException("A planilha não contém cursos para importar.");
        }
    }

    private static void importarCursos(
            ImportacaoService service,
            String nomeArquivo,
            int idUsuario,
            List<CursoImportadoDTO> cursos
    ) {
        Importacao importacao = new Importacao(
                null,
                nomeArquivo,
                LocalDate.now().toString(),
                idUsuario
        );
        service.importar(importacao, cursos);
    }

    private static int buscarPrimeiroUsuario(ConexaoBanco conexao) {
        Integer idUsuario = conexao.getJdbcTemplate().query(
                "SELECT idUsuario FROM usuario ORDER BY idUsuario LIMIT 1",
                resultado -> resultado.next()
                        ? resultado.getInt("idUsuario")
                        : null
        );
        if (idUsuario == null) {
            throw new IllegalStateException(
                    "Não há usuários cadastrados. Cadastre um usuário antes de importar."
            );
        }
        return idUsuario;
    }

    private static ImportacaoService criarImportacaoService(ConexaoBanco conexao) {
        var jdbc = conexao.getJdbcTemplate();

        return new ImportacaoService(
                new ImportacaoRepository(jdbc),
                new InfoCursoRepository(jdbc),
                new InfoMatriculaRepository(jdbc),
                new InfoConcluintesRepository(jdbc),
                new QuantidadeMatriculasIdadeRepository(jdbc),
                new QuantidadeMatriculasRacaRepository(jdbc),
                new QuantidadeMatriculasSexoRepository(jdbc),
                new QuantidadeMatriculasTurnoRepository(jdbc),
                new QuantidadeMatriculasOutrosRepository(jdbc),
                new QuantidadeMatriculasRedeRepository(jdbc),
                new QuantidadeConcluintesIdadeRepository(jdbc),
                new QuantidadeConcluintesOutrosRepository(jdbc),
                new QuantidadeConcluintesRacaRepository(jdbc),
                new QuantidadeConcluintesSexoRepository(jdbc),
                new QuantidadeConcluintesTurnoRepository(jdbc),
                new QuantidadeConcluintesRedeRepository(jdbc)
        );
    }

    private static void fecharConexao(ConexaoBanco conexao, DatetimeService time) {
        try {
            conexao.getBasicDataSource().close();
        } catch (SQLException e) {
            registrarErro("banco", e, time);
        }
    }

    private static void logInfo(String mensagem, DatetimeService time) {
        System.out.println(time.horaAtual() + " | INFO | " + mensagem);
    }

    private static void registrarErro(String nome, Exception e, DatetimeService time) {
        Throwable causa = e;
        while (causa.getCause() != null && causa.getCause() != causa) {
            causa = causa.getCause();
        }
        String mensagem = causa.getMessage() == null
                ? causa.getClass().getSimpleName()
                : causa.getMessage();
        System.err.println(time.horaAtual() + " | ERRO | " + nome + ": " + mensagem);
    }
}
