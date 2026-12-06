
package br.com.code_squad;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import br.com.code_squad.classes.dto.CursoImportadoDTO;
import br.com.code_squad.classes.model.importacao.Importacao;
import br.com.code_squad.classes.repository.LogRepository;
import br.com.code_squad.classes.repository.importacao.ImportacaoRepository;
import br.com.code_squad.classes.repository.importacao.InfoCursoRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.InfoConcluintesRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesIdadeRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesOutrosRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesRacaRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesRedeRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesSexoRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.QuantidadeConcluintesTurnoRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.InfoMatriculaRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasIdadeRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasOutrosRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasRacaRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasRedeRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasSexoRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.QuantidadeMatriculasTurnoRepository;
import br.com.code_squad.classes.service.ImportacaoResultado;
import br.com.code_squad.classes.service.ImportacaoService;
import software.amazon.awssdk.services.s3.model.S3Object;

public class Main {

    private static final Logger LOGGER = LogManager.getLogger(Main.class);
    private static final PrintStream OUTPUT =
            new PrintStream(System.out, true, StandardCharsets.UTF_8);

    public static void main(String[] args) {
        StatusLogger statusLogger = new StatusLogger();
        boolean sucesso = args.length == 0
                ? processarBucket(statusLogger)
                : processarArquivoLocal(args, statusLogger);

        if (!sucesso) {
            System.exit(1);
        }
    }

    private static boolean processarArquivoLocal(String[] args, StatusLogger statusLogger) {
        String nomeCompleto = args[0];
        String nomeArquivo = Path.of(nomeCompleto).getFileName().toString();
        String idStatus = "local-" + nomeSemExtensao(nomeArquivo)
                .replaceAll("[^A-Za-z0-9._-]", "_");

        List<CursoImportadoDTO> cursos;

        try {
            cursos = new LeituraDados().extrairCursos(nomeCompleto);
            validarCursos(cursos);
        } catch (Exception e) {
            LOGGER.error("[ERRO] Falha ao extrair arquivo {}: {}",
                    nomeArquivo, causaSegura(e));
            return false;
        }

        ConexaoMySql conexao = null;

        try {
            conexao = new ConexaoMySql();
            int idUsuario = args.length > 1
                    ? Integer.parseInt(args[1])
                    : buscarPrimeiroUsuario(conexao);

            Importacao importacao = new Importacao(
                    null,
                    nomeArquivo,
                    LocalDate.now().toString(),
                    idUsuario
            );

            ImportacaoResultado resultado;

            try {
                resultado = criarServicoImportacao(conexao).importar(importacao, cursos);
            } catch (Exception e) {
                registrarErroMysql(statusLogger, idStatus, nomeArquivo, e);
                return false;
            }

            statusLogger.registrar(
                    idStatus,
                    "MYSQL",
                    "OK",
                    resultado.quantidadePorTabela().get("info_curso") + " cursos importados"
            );

            OUTPUT.println("[OK] Importação concluída: " + nomeArquivo);
            return true;

        } catch (Exception e) {
            LOGGER.error("[ERRO] Falha ao preparar importação de {}: {}",
                    nomeArquivo, causaSegura(e));
            return false;
        } finally {
            if (conexao != null) {
                fecharConexao(conexao);
            }
        }
    }

    private static boolean processarBucket(StatusLogger statusLogger) {
        boolean houveFalha = false;

        try (ClienteS3 clienteS3 = new ClienteS3()) {
            List<S3Object> objetos = clienteS3.listarPlanilhas();
            if (objetos.isEmpty()) {
                return true;
            }

            ConexaoMySql conexao = new ConexaoMySql();
            try {
                ImportacaoRepository importacaoRepository = new ImportacaoRepository(
                        conexao.getJdbcTemplate()
                );
                ImportacaoService service = criarServicoImportacao(conexao);
                LogRepository logRepository = new LogRepository(
                        conexao.getJdbcTemplate()
                );

                for (S3Object objeto : objetos) {
                    String chave = objeto.key();
                    Map<String, String> metadados = Map.of();

                    try {
                        metadados = clienteS3.obterMetadados(chave);
                    } catch (RuntimeException e) {
                        LOGGER.error("[ERRO] Falha ao obter metadados de {}: {}",
                                chave, causaSegura(e));
                        houveFalha = true;
                        continue;
                    }

                    String idStatus = calcularIdStatus(chave, metadados);
                    String nomeOriginal = metadados.get("nomeoriginal");
                    String nomeArquivo = nomeOriginal == null || nomeOriginal.isBlank()
                            ? chave
                            : nomeOriginal;

                    Integer idImportacao = idImportacaoNumerico(metadados);
                    if (idImportacao == null) {
                        idImportacao = statusLogger.obterIdImportacao(idStatus);
                    }

                    if (statusLogger.contarErros(idStatus, "MYSQL") >= 3) {
                        continue;
                    }

                    if (statusLogger.etapaConcluida(idStatus, "MYSQL")) {
                        try {

                            clienteS3.moverParaBucketLimpo(chave, idImportacao);

                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    "APAGADO",
                                    "OK",
                                    "arquivo removido do bucket sujo"
                            );

                            logRepository.inserir(
                                    metadadoUsuario(metadados),
                                    "DELETE",
                                    "Excluiu arquivo " + nomeArquivo + " do bucket sujo"
                            );

                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    "LIMPO",
                                    "OK",
                                    "copiado para " + chave
                            );
                            OUTPUT.println("[OK] Arquivo arquivado: " + nomeArquivo);
                        } catch (RuntimeException e) {
                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    "LIMPO",
                                    "ERRO",
                                    causaSegura(e)
                            );
                            OUTPUT.println("[ERRO] Falha ao arquivar arquivo: " + nomeArquivo);
                            houveFalha = true;
                        }
                        continue;
                    }

                    if (idImportacao != null) {
                        try {
                            if (!importacaoRepository.existe(idImportacao)) {
                                LOGGER.error("[ERRO] Importação {} não encontrada no banco.",
                                        idImportacao);
                                houveFalha = true;
                                continue;
                            }
                        } catch (RuntimeException e) {
                            LOGGER.error("[ERRO] Falha ao verificar importação {}: {}",
                                    idImportacao, causaSegura(e));
                            houveFalha = true;
                            continue;
                        }
                    }

                    Path arquivoTemporario = null;
                    try {
                        arquivoTemporario = Files.createTempFile(
                                "evolua-importacao-",
                                ".xlsx"
                        );

                        try (InputStream arquivo = clienteS3.abrirObjeto(chave)) {
                            Files.copy(
                                    arquivo,
                                    arquivoTemporario,
                                    StandardCopyOption.REPLACE_EXISTING
                            );
                        }

                        List<CursoImportadoDTO> cursos;

                        try {
                            cursos = new LeituraDados().extrairCursos(arquivoTemporario);
                            validarCursos(cursos);

                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    "EXTRACAO",
                                    "OK",
                                    cursos.size() + " cursos extraidos"
                            );
                        } catch (Exception e) {
                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    "EXTRACAO",
                                    "ERRO",
                                    causaSegura(e)
                            );
                            houveFalha = true;
                            continue;
                        }

                        Importacao importacao;
                        if (idImportacao != null) {
                            importacao = new Importacao(
                                    idImportacao,
                                    nomeArquivo,
                                    LocalDate.now().toString(),
                                    metadadoUsuario(metadados)
                            );
                        } else {
                            importacao = new Importacao(
                                    null,
                                    nomeArquivo,
                                    LocalDate.now().toString(),
                                    metadadoUsuario(metadados)
                            );
                        }

                        ImportacaoResultado resultado;

                        try {
                            resultado = service.importar(importacao, cursos);
                        } catch (Exception e) {
                            registrarErroMysql(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    idImportacao != null ? idImportacao.toString() : idStatus,
                                    nomeArquivo,
                                    e
                            );
                            houveFalha = true;
                            continue;
                        }

                        registrarStatus(
                                clienteS3,
                                statusLogger,
                                idStatus,
                                resultado.idImportacao().toString(),
                                "MYSQL",
                                "OK",
                                resultado.quantidadePorTabela().get("info_curso")
                                        + " cursos importados"
                        );

                        statusLogger.registrar(
                                idStatus,
                                "ID_IMPORTACAO",
                                "OK",
                                resultado.idImportacao().toString()
                        );

                        try {
                            clienteS3.gravarResultadoImportacao(resultado);
                        } catch (RuntimeException e) {
                            LOGGER.error("[ERRO] Falha ao salvar resultado no S3: {}",
                                    causaSegura(e));
                            houveFalha = true;
                        }

                        logRepository.inserir(
                                metadadoUsuario(metadados),
                                "INFO",
                                "Importou arquivo " + nomeArquivo
                        );

                        OUTPUT.println("[OK] Importação concluída: " + nomeArquivo);

                        try {
                            clienteS3.moverParaBucketLimpo(
                                    chave,
                                    resultado.idImportacao()
                            );
                            
                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    resultado.idImportacao().toString(),
                                    "APAGADO",
                                    "OK",
                                    "arquivo removido do bucket sujo"
                            );

                            logRepository.inserir(
                                    metadadoUsuario(metadados),
                                    "DELETE",
                                    "Excluiu arquivo " + nomeArquivo + " do bucket sujo"
                            );

                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    resultado.idImportacao().toString(),
                                    "LIMPO",
                                    "OK",
                                    "movido para importacao-"
                                            + resultado.idImportacao() + ".xlsx"
                            );
                            OUTPUT.println("[OK] Arquivo arquivado: " + nomeArquivo);
                        } catch (RuntimeException e) {
                            registrarStatus(
                                    clienteS3,
                                    statusLogger,
                                    idStatus,
                                    resultado.idImportacao().toString(),
                                    "LIMPO",
                                    "ERRO",
                                    causaSegura(e)
                            );
                            OUTPUT.println("[ERRO] Falha ao arquivar arquivo: " + nomeArquivo);
                            houveFalha = true;
                        }
                    } catch (Exception e) {
                        LOGGER.error(
                                "[ERRO] Falha ao processar arquivo {}: {}",
                                nomeArquivo,
                                causaSegura(e)
                        );
                        houveFalha = true;
                    } finally {
                        if (arquivoTemporario != null) {
                            try {
                                Files.deleteIfExists(arquivoTemporario);
                            } catch (IOException e) {
                                LOGGER.error(
                                        "[ERRO] Falha ao remover arquivo temporário {}.",
                                        arquivoTemporario
                                );
                            }
                        }
                    }
                }
            } finally {
                fecharConexao(conexao);
            }

            return !houveFalha;
        } catch (RuntimeException e) {
            LOGGER.error("[ERRO] Falha ao acessar S3: {}", causaSegura(e));
            return false;
        }
    }

    private static void registrarErroMysql(
            StatusLogger statusLogger,
            String idStatus,
            String nomeArquivo,
            Throwable erro) {

        statusLogger.registrar(idStatus, "MYSQL", "ERRO", causaSegura(erro));
        if (statusLogger.contarErros(idStatus, "MYSQL") == 3) {
            OUTPUT.println("[ERRO] Falha na importação: " + nomeArquivo);
        }
    }

    private static void registrarErroMysql(
            ClienteS3 clienteS3,
            StatusLogger statusLogger,
            String idStatusLocal,
            String idStatusS3,
            String nomeArquivo,
            Throwable erro) {

        registrarErroMysql(statusLogger, idStatusLocal, nomeArquivo, erro);
        clienteS3.registrarStatus(
                idStatusS3,
                "MYSQL",
                "ERRO",
                causaSegura(erro)
        );
    }

    private static void registrarStatus(
            ClienteS3 clienteS3,
            StatusLogger statusLogger,
            String idStatusLocal,
            String idStatusS3,
            String etapa,
            String status,
            String detalhe) {

        statusLogger.registrar(idStatusLocal, etapa, status, detalhe);
        clienteS3.registrarStatus(idStatusS3, etapa, status, detalhe);
    }

    private static void validarCursos(List<CursoImportadoDTO> cursos) {
        if (cursos == null || cursos.isEmpty()) {
            throw new IllegalArgumentException(
                    "A planilha não contém cursos para importar."
            );
        }
    }

    private static ImportacaoService criarServicoImportacao(ConexaoMySql conexao) {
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
                new QuantidadeConcluintesRedeRepository(jdbc),
                new DataSourceTransactionManager(conexao.getBasicDataSource())
        );
    }

    private static int buscarPrimeiroUsuario(ConexaoMySql conexao) {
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

    private static void fecharConexao(ConexaoMySql conexao) {
        try {
            conexao.getBasicDataSource().close();
        } catch (SQLException e) {
            LOGGER.error("[ERRO] Falha ao fechar a conexão com o MySQL.");
        }
    }

    private static Integer idImportacaoNumerico(Map<String, String> metadados) {
        String valor = metadados.get("idimportacao");
        if (valor == null) {
            return null;
        }

        try {
            return Integer.parseInt(valor.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int metadadoUsuario(Map<String, String> metadados) {
        String valor = metadados.get("idusuario");
        if (valor == null) {
            return 1;
        }

        try {
            return Integer.parseInt(valor.trim());
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private static String calcularIdStatus(String chave, Map<String, String> metadados) {
        Integer idImportacao = idImportacaoNumerico(metadados);
        if (idImportacao != null) {
            return idImportacao.toString();
        }
        return "arquivo-" + nomeSemExtensao(chave)
                .replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String nomeSemExtensao(String chave) {
        int barra = chave.lastIndexOf('/');
        String nome = barra >= 0 ? chave.substring(barra + 1) : chave;
        int ponto = nome.lastIndexOf('.');
        return ponto >= 0 ? nome.substring(0, ponto) : nome;
    }

    private static String causaSegura(Throwable erro) {
        Throwable causa = erro;
        while (causa.getCause() != null && causa.getCause() != causa) {
            causa = causa.getCause();
        }

        String mensagem = causa.getMessage();
        if (mensagem != null
                && mensagem.startsWith("Dado numérico inválido na célula ")) {
            return mensagem;
        }
        return causa.getClass().getSimpleName();
    }
}
