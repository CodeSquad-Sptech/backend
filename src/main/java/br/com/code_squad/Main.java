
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
import br.com.code_squad.classes.service.EmailService;
import br.com.code_squad.classes.service.ImportacaoService;
import br.com.code_squad.classes.service.S3Service;
import io.github.cdimascio.dotenv.Dotenv;

import java.io.InputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.dao.DataAccessException;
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
    private static final DateTimeFormatter FORMATO_LOG_TERMINAL =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private static void logTerminal(String mensagem) {
        String detalhe = mensagem.replace("\r", " ").replace("\n", " ");
        OUTPUT.println(
                LocalDateTime.now().format(FORMATO_LOG_TERMINAL)
                        + " - JAVA: " + detalhe
        );
    }

    public static void main(String[] args) {
        logTerminal("[INFO] Iniciando importador em modo " + (args.length == 0 ? "S3." : "arquivo local."));
        boolean sucesso = args.length == 0
        ? processarBucket()
        : processarArquivoLocal(args, new StatusLogger());

        logTerminal(sucesso ? "[INFO] Execução concluída." : "[ERRO] Execução encerrada com falha. Consulte a etapa acima.");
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
            logTerminal("[LEITURA] Abrindo arquivo local: " + nomeArquivo);
            cursos = new LeituraDados().extrairCursos(nomeCompleto);
            validarCursos(cursos);
            logTerminal("[LEITURA] Registros de curso validados: " + cursos.size());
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

            LogRepository historico = new LogRepository(conexao.getJdbcTemplate());
            logTerminal("[MYSQL] Gravando " + cursos.size() + " registros de curso de " + nomeArquivo);
            ImportacaoResultado resultado;

            try {
                resultado = criarServicoImportacao(conexao).importar(importacao, cursos);
            } catch (Exception e) {
                historico.inserir(idUsuario, "ERRO", "Falha ao importar " + nomeArquivo + ": " + causaSegura(e));
                registrarErroMysql(statusLogger, idStatus, nomeArquivo, e);
                return false;
            }

            statusLogger.registrar(
                    idStatus,
                    "MYSQL",
                    "OK",
                    resultado.quantidadePorTabela().get("info_curso") + " cursos importados"
            );

            String resumo = "[MYSQL] Importação concluída: " + cursos.size() + " registros de curso de " + nomeArquivo;
            logTerminal(resumo);
            historico.inserir(idUsuario, "INFO", resumo);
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

    private static boolean processarBucket() {
        boolean houveFalha = false;

        try (ClienteS3 clienteS3 = new ClienteS3()) {
            logTerminal("[S3] Procurando planilhas pendentes.");
            List<S3Object> objetos = clienteS3.listarPlanilhas();
            logTerminal("[S3] Planilhas encontradas: " + objetos.size());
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
                    logTerminal("[S3] Verificando arquivo: " + chave);
                    Map<String, String> metadados;

                    try {
                        metadados = clienteS3.obterMetadados(chave);
                    } catch (RuntimeException e) {
                        logTerminal("Falha ao obter metadados de " + chave
                                + ": " + causaSegura(e));
                        houveFalha = true;
                        continue;
                    }

                    String nomeOriginal = metadados.get("nomeoriginal");
                    String nomeArquivo = nomeOriginal == null || nomeOriginal.isBlank()
                            ? chave
                            : nomeOriginal;

                    Integer idImportacao = idImportacaoNumerico(metadados);
                    if (idImportacao == null) {
                        logTerminal("Falha ao processar " + nomeArquivo
                                + ": metadado idimportacao ausente ou inválido.");
                        houveFalha = true;
                        continue;
                    }

                    try {
                        if (!importacaoRepository.existe(idImportacao)) {
                            logTerminal("Importação " + idImportacao
                                    + " não encontrada no MySQL.");
                            houveFalha = true;
                            continue;
                        }

                        if (importacaoRepository.possuiCursosImportados(idImportacao)) {
                            clienteS3.finalizarArquivo(chave);
                            logTerminal("Dados já existentes no MySQL; arquivo removido: "
                                    + nomeArquivo);
                            continue;
                        }
                    } catch (RuntimeException e) {
                        logTerminal("Falha ao verificar ou remover a importação "
                                + idImportacao + ": " + causaSegura(e));
                        houveFalha = true;
                        continue;
                    }

                    Path arquivoTemporario = null;
                    try {
                        arquivoTemporario = Files.createTempFile(
                                "evolua-importacao-",
                                ".xlsx"
                        );

                        logTerminal("[S3] Baixando arquivo da importação " + idImportacao + ": " + nomeArquivo);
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
                            logTerminal(cursos.size() + " linhas extraídas e validadas.");
                        } catch (Exception e) {
                            logTerminal("Falha ao extrair dados de " + nomeArquivo
                                    + ": " + causaSegura(e));
                            houveFalha = true;
                            continue;
                        }

                        Importacao importacao = new Importacao(
                                idImportacao,
                                nomeArquivo,
                                LocalDate.now().toString(),
                                metadadoUsuario(metadados)
                        );

                        ImportacaoResultado resultado;

                        try {
                            logTerminal("Inserindo dados no MySQL...");
                            resultado = service.importar(importacao, cursos);
                            logTerminal("Dados inseridos no MySQL com sucesso!");

                        } catch (DataAccessException e) {
                            logTerminal("Falha ao inserir os dados no MySQL: "
                                    + causaSegura(e));

                            logRepository.inserir(
                                    metadadoUsuario(metadados),
                                    "ERRO",
                                    "Importação " + idImportacao + ": falha na gravação MySQL (" + causaSegura(e) + ")"
                            );

                            houveFalha = true;
                            continue;

                        } catch (Exception e) {
                            logTerminal("Falha ao processar a importação de "
                                    + nomeArquivo + ": " + causaSegura(e));
                            houveFalha = true;
                            continue;
                        }

                        String resumo = "Importação " + idImportacao + " concluída: " + cursos.size() + " registros de " + nomeArquivo;

                        logRepository.inserir(
                                metadadoUsuario(metadados),
                                "INFO",
                                resumo
                        );

                        try {
                            clienteS3.finalizarArquivo(chave);
                            logTerminal("Arquivo"  + nomeArquivo + " removido"
                                   );
                        } catch (RuntimeException e) {
                            logTerminal("Falha ao remover"
                                    + nomeArquivo + ": " + causaSegura(e));
                            houveFalha = true;
                        }
                    } catch (Exception e) {
                        logTerminal("Falha ao processar arquivo " + nomeArquivo
                                + ": " + causaSegura(e));
                        houveFalha = true;
                    } finally {
                        if (arquivoTemporario != null) {
                            try {
                                Files.deleteIfExists(arquivoTemporario);
                            } catch (IOException e) {
                                logTerminal("Falha ao remover arquivo temporário "
                                        + arquivoTemporario + ": " + causaSegura(e));
                            }
                        }
                    }
                }
            } finally {
                fecharConexao(conexao);
            }
            
        if (!houveFalha) {
            logTerminal("Processamento concluído.");
        }

        return !houveFalha;
        } catch (RuntimeException e) {
            logTerminal("Falha ao acessar o S3: " + causaSegura(e));
            return false;
        }
    }

    private static void registrarErroMysql(
        StatusLogger statusLogger,
        String idStatus,
        String nomeArquivo,
        Throwable erro) {

    statusLogger.registrar(
            idStatus,
            "MYSQL",
            "ERRO",
            causaSegura(erro)
    );

    logTerminal("[ERRO] Falha ao gravar " + nomeArquivo + " no MySQL: " + causaSegura(erro));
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
            return Integer.valueOf(valor.trim());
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
