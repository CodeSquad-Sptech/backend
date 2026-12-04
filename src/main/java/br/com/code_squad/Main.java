package br.com.code_squad;

import br.com.code_squad.classes.dto.CursoImportadoDTO;
import br.com.code_squad.classes.model.importacao.Importacao;
import br.com.code_squad.classes.repository.importacao.ImportacaoRepository;
import br.com.code_squad.classes.repository.importacao.InfoCursoRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.InfoConcluintesRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.*;
import br.com.code_squad.classes.repository.importacao.matriculas.InfoMatriculaRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.*;
import br.com.code_squad.classes.service.DataHoraService;
import br.com.code_squad.classes.service.ImportacaoService;
import br.com.code_squad.classes.service.ImportacaoResultado;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Main {

    private static final Logger LOGGER = LogManager.getLogger(Main.class);
    private static final Pattern CHAVE_ANTIGA =
            Pattern.compile("^importacao-(\\d+)\\.xlsx$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOME_COM_ID = Pattern.compile("^(\\d+)-(.+)$");

    public static void main(String[] args) {
        boolean sucesso;
        try (ImportacaoLogService logs = new ImportacaoLogService()) {
            sucesso = args.length == 0
                    ? processarBucket(logs)
                    : processarArquivoLocal(args, logs);
        } catch (RuntimeException e) {
            LOGGER.error("Falha ao iniciar ou finalizar o processamento.", e);
            sucesso = false;
        }

        if (!sucesso) {
            System.exit(1);
        }
    }

    private static boolean processarArquivoLocal(String[] args, ImportacaoLogService logs) {
        DataHoraService dataHora = new DataHoraService();
        String nome = args[0];
        String nomeArquivo = Path.of(nome).getFileName().toString();
        ImportacaoLogService.ContextoImportacao contexto = logs.novaImportacao(nomeArquivo);
        ConexaoMySql conexao = null;
        Importacao importacao = null;

        try {
            Path arquivo = Path.of(nome);
            contexto.registrar("ARQUIVO_LOCAL", "LOCALIZADO", "Arquivo local identificado.", null);
            contexto.registrar("LEITURA_XLSX", "INICIADO", "Início da leitura do arquivo XLSX.", null);
            List<CursoImportadoDTO> cursos;
            try {
                cursos = new LeitorXlsx().extrairCursos(arquivo);
            } catch (RuntimeException e) {
                contexto.registrar("LEITURA_XLSX", "ERRO",
                        "Falha ao ler o arquivo XLSX: " + causaSegura(e), null);
                throw e;
            }
            contexto.registrar("LEITURA_XLSX", "CONCLUIDO", "Leitura do arquivo XLSX concluída.",
                    cursos.size());
            contexto.registrar("CURSOS", "IDENTIFICADOS", "Cursos encontrados no arquivo.", cursos.size());
            validarCursos(cursos);

            conexao = new ConexaoMySql();
            verificarConexaoBanco(conexao, contexto);
            int idUsuario = args.length > 1
                    ? Integer.parseInt(args[1])
                    : buscarPrimeiroUsuario(conexao);
            ImportacaoService service = criarServicoImportacao(conexao);
            importacao = criarImportacao(nomeArquivo, idUsuario);
            importarCursos(service, importacao, cursos, contexto);
            logInfo("Concluído: " + cursos.size() + " cursos", dataHora);
            return true;
        } catch (Exception e) {
            if (importacao != null) {
                contexto.definirIdImportacao(importacao.getIdImportacao());
            }
            registrarFalhaImportacao(contexto, e, "Falha na importação do arquivo local.");
            registrarErro(nome, e, dataHora);
            return false;
        } finally {
            contexto.finalizar();
            if (conexao != null) {
                fecharConexao(conexao, dataHora);
            }
        }
    }

    private static boolean processarBucket(ImportacaoLogService logs) {
        DataHoraService dataHora = new DataHoraService();
        boolean falhaNaBusca = false;
        logs.registrar("BUSCA_S3", "INICIADO", null, "Início da busca de arquivos XLSX no S3.", null);
        try (ClienteS3 clienteS3 = new ClienteS3()) {
            List<S3Object> objetos;
            try {
                objetos = clienteS3.listarPlanilhas();
            } catch (RuntimeException e) {
                falhaNaBusca = true;
                logs.registrar("BUSCA_S3", "ERRO", null,
                        "Falha ao localizar arquivos XLSX no S3: " + causaSegura(e), null);
                throw e;
            }
            logs.registrar("BUSCA_S3", "CONCLUIDO", null,
                    "Busca de arquivos XLSX no S3 concluída.", objetos.size());
            if (objetos.isEmpty()) {
                return true;
            }

            ConexaoMySql conexao = new ConexaoMySql();
            int importacoesConcluidas = 0;
            try {
                ImportacaoService service = criarServicoImportacao(conexao);
                for (S3Object objeto : objetos) {
                    String chave = objeto.key();
                    ChaveImportacao chaveImportacao = analisarChave(chave);
                    String nomeArquivo = chaveImportacao.nomeArquivo();
                    ImportacaoLogService.ContextoImportacao contexto = logs.novaImportacao(nomeArquivo);
                    Importacao importacao = null;
                    boolean importacaoConfirmada = false;
                    try {
                        contexto.registrar("ARQUIVO_S3", "LOCALIZADO",
                                "Arquivo localizado no S3. Chave: " + chave, null);
                        logInfo("Importando: " + chave, dataHora);
                        contexto.registrar("DOWNLOAD_S3", "INICIADO",
                                "Início do download do objeto: " + chave, null);
                        Path arquivoTemporario = Files.createTempFile("evolua-importacao-", ".xlsx");
                        try {
                            try (InputStream arquivo = clienteS3.abrirObjeto(chave)) {
                                Files.copy(arquivo, arquivoTemporario, StandardCopyOption.REPLACE_EXISTING);
                            } catch (Exception e) {
                                contexto.registrar("DOWNLOAD_S3", "ERRO",
                                        "Falha ao baixar o objeto do S3: " + causaSegura(e), null);
                                throw e;
                            }
                            contexto.registrar("DOWNLOAD_S3", "CONCLUIDO",
                                    "Download do arquivo concluído.", null);
                            contexto.registrar("LEITURA_XLSX", "INICIADO",
                                    "Início da leitura do arquivo XLSX.", null);
                            List<CursoImportadoDTO> cursos;
                            try {
                                cursos = new LeitorXlsx().extrairCursos(arquivoTemporario);
                            } catch (RuntimeException e) {
                                contexto.registrar("LEITURA_XLSX", "ERRO",
                                        "Falha ao ler o arquivo XLSX: " + causaSegura(e), null);
                                throw e;
                            }
                            contexto.registrar("LEITURA_XLSX", "CONCLUIDO",
                                    "Leitura do arquivo XLSX concluída.", cursos.size());
                            contexto.registrar("CURSOS", "IDENTIFICADOS",
                                    "Cursos encontrados no arquivo.", cursos.size());
                            validarCursos(cursos);

                            verificarConexaoBanco(conexao, contexto);
                            int idUsuario = chaveImportacao.fkInstituicao() == null
                                    ? buscarPrimeiroUsuario(conexao)
                                    : buscarUsuarioDaInstituicao(conexao, chaveImportacao.fkInstituicao());
                            importacao = criarImportacao(nomeArquivo, idUsuario);
                            importarCursos(service, importacao, cursos, contexto);
                            importacaoConfirmada = true;
                            clienteS3.renomearObjetoComoAdicionado(chave);
                            logInfo("Concluído: " + cursos.size() + " cursos", dataHora);
                            importacoesConcluidas++;
                        } finally {
                            try {
                                Files.deleteIfExists(arquivoTemporario);
                            } catch (IOException e) {
                                LOGGER.error("Não foi possível remover o arquivo temporário de importação.", e);
                            }
                        }
                    } catch (Exception e) {
                        if (importacao != null) {
                            contexto.definirIdImportacao(importacao.getIdImportacao());
                        }
                        if (importacaoConfirmada) {
                            contexto.registrar("MARCAR_ARQUIVO_PROCESSADO", "ERRO",
                                    "A importação foi confirmada no MySQL, mas não foi possível marcar "
                                            + "o arquivo como processado: " + causaSegura(e), null);
                        } else {
                            registrarFalhaImportacao(contexto, e,
                                    "Falha ao processar o arquivo localizado no S3.");
                        }
                        registrarErro(chave, e, dataHora);
                    } finally {
                        contexto.finalizar();
                    }
                }
            } finally {
                fecharConexao(conexao, dataHora);
            }
            return importacoesConcluidas > 0;
        } catch (Exception e) {
            if (!falhaNaBusca) {
                logs.registrar("PROCESSAMENTO_S3", "ERRO", null,
                        "Falha no processamento dos arquivos do S3: " + causaSegura(e), null);
            }
            registrarErro("S3", e, dataHora);
            return false;
        }
    }

    private static void validarCursos(List<CursoImportadoDTO> cursos) {
        if (cursos.isEmpty()) {
            throw new IllegalArgumentException("A planilha não contém cursos para importar.");
        }
    }

    private static Importacao criarImportacao(String nomeArquivo, int idUsuario) {
        return new Importacao(
                null,
                nomeArquivo,
                LocalDate.now().toString(),
                idUsuario
        );
    }

    private static void importarCursos(
            ImportacaoService service,
            Importacao importacao,
            List<CursoImportadoDTO> cursos,
            ImportacaoLogService.ContextoImportacao contexto
    ) {
        contexto.registrar("IMPORTACAO_INICIADA", "INICIADO",
                "Início da importação dos dados para o MySQL.", null);
        contexto.registrar("TRANSACAO_MYSQL", "INICIADA", "Início da transação MySQL.", null);
        try {
            ImportacaoResultado resultado = service.importar(importacao, cursos);
            contexto.definirIdImportacao(resultado.idImportacao());
            contexto.registrar("TRANSACAO_MYSQL", "CONFIRMADA",
                    "Transação MySQL confirmada.", null);
            for (Map.Entry<String, Integer> entrada : resultado.quantidadePorTabela().entrySet()) {
                contexto.registrar("INSERCAO_MYSQL", "CONFIRMADA",
                        "Registros confirmados na tabela " + entrada.getKey() + ".",
                        entrada.getValue());
            }
            contexto.registrar("IMPORTACAO_SUCESSO", "SUCESSO",
                    "Importação confirmada no MySQL.", cursos.size());
        } catch (RuntimeException e) {
            contexto.definirIdImportacao(importacao.getIdImportacao());
            contexto.registrar("INSERCAO_MYSQL", "ERRO",
                    "Falha ao inserir dados nas tabelas do MySQL: " + causaSegura(e), null);
            contexto.registrar("TRANSACAO_MYSQL", "ERRO",
                    "Transação MySQL falhou ou foi revertida: " + causaSegura(e), null);
            throw e;
        }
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

    private static int buscarUsuarioDaInstituicao(ConexaoMySql conexao, int idInstituicao) {
        Integer idUsuario = conexao.getJdbcTemplate().query(
                "SELECT idUsuario FROM usuario WHERE fkInstituicao = ? ORDER BY idUsuario LIMIT 1",
                resultado -> resultado.next() ? resultado.getInt("idUsuario") : null,
                idInstituicao
        );
        if (idUsuario == null) {
            throw new IllegalStateException(
                    "Não há usuários cadastrados para a instituição " + idInstituicao + "."
            );
        }
        return idUsuario;
    }

    private static void verificarConexaoBanco(
            ConexaoMySql conexao,
            ImportacaoLogService.ContextoImportacao contexto
    ) throws SQLException {
        contexto.registrar("CONEXAO_MYSQL", "INICIADA", "Início da conexão com o MySQL.", null);
        try (var conexaoAberta = conexao.getBasicDataSource().getConnection()) {
            contexto.registrar("CONEXAO_MYSQL", "ESTABELECIDA",
                    "Conexão com o MySQL estabelecida.", null);
        } catch (SQLException | RuntimeException e) {
            contexto.registrar("CONEXAO_MYSQL", "ERRO",
                    "Falha ao conectar ao MySQL: " + causaSegura(e), null);
            throw e;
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

    private static void fecharConexao(ConexaoMySql conexao, DataHoraService dataHora) {
        try {
            conexao.getBasicDataSource().close();
        } catch (SQLException e) {
            registrarErro("banco", e, dataHora);
        }
    }

    private static void logInfo(String mensagem, DataHoraService dataHora) {
        LOGGER.info("{} | {}", dataHora.dataHoraAtual(), mensagem);
    }

    private static void registrarErro(String nome, Exception e, DataHoraService dataHora) {
        LOGGER.error("{} | Falha em {}: {}", dataHora.dataHoraAtual(), nome, causaSegura(e), e);
    }

    private static void registrarFalhaImportacao(
            ImportacaoLogService.ContextoImportacao contexto,
            Exception e,
            String mensagem
    ) {
        contexto.registrar("IMPORTACAO_ERRO", "ERRO",
                mensagem + " Causa: " + causaSegura(e), null);
    }

    private static String causaSegura(Throwable erro) {
        Throwable causa = erro;
        while (causa.getCause() != null && causa.getCause() != causa) {
            causa = causa.getCause();
        }
        String mensagem = causa.getMessage();
        if (mensagem != null && mensagem.startsWith("Dado numérico inválido na célula ")) {
            return mensagem;
        }
        return causa.getClass().getSimpleName();
    }

    private static ChaveImportacao analisarChave(String chave) {
        String[] segmentos = chave.split("/", -1);
        String nomeArquivo = segmentos[segmentos.length - 1];
        Integer fkInstituicao = inteiroOuNulo(segmentos[0]);
        Integer idImportacao = null;

        if (segmentos.length == 2) {
            Matcher chaveAntiga = CHAVE_ANTIGA.matcher(segmentos[1]);
            if (chaveAntiga.matches()) {
                idImportacao = inteiroOuNulo(chaveAntiga.group(1));
            } else {
                Matcher nomeComId = NOME_COM_ID.matcher(segmentos[1]);
                if (nomeComId.matches()) {
                    idImportacao = inteiroOuNulo(nomeComId.group(1));
                    if (idImportacao != null) {
                        nomeArquivo = nomeComId.group(2);
                    }
                }
            }
        } else if (segmentos.length >= 3) {
            idImportacao = inteiroOuNulo(segmentos[1]);
        }

        return new ChaveImportacao(fkInstituicao, idImportacao, nomeArquivo);
    }

    private static Integer inteiroOuNulo(String valor) {
        try {
            return Integer.valueOf(valor);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private record ChaveImportacao(Integer fkInstituicao, Integer idImportacao, String nomeArquivo) {
    }
}
