package br.com.code_squad;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ImportacaoLogService implements AutoCloseable {

    private static final Logger LOGGER = LogManager.getLogger(ImportacaoLogService.class);
    private static final String PREFIXO_LOGS = "logs/";
    private final String bucket;
    private final S3Client s3;

    public ImportacaoLogService() {
        String bucketConfigurado = System.getenv("S3_BUCKET_SUJO");
        if (bucketConfigurado == null || bucketConfigurado.isBlank()) {
            throw new IllegalStateException("A variável de ambiente S3_BUCKET_SUJO é obrigatória.");
        }
        this.bucket = bucketConfigurado;

        String regiaoConfigurada = System.getenv("AWS_REGION");
        Region regiao = regiaoConfigurada == null || regiaoConfigurada.isBlank()
                ? Region.US_EAST_1
                : Region.of(regiaoConfigurada);

        this.s3 = S3Client.builder()
                .credentialsProvider(DefaultCredentialsProvider.create())
                .region(regiao)
                .build();
    }

    public ContextoImportacao novaImportacao(String arquivo) {
        return new ContextoImportacao(arquivo);
    }

    public void registrar(String etapa, String status, String arquivo, String mensagem,
                          Integer quantidadeRegistros) {
        enviar(new EventoLog(null, etapa, status, Instant.now(), arquivo, mensagem, quantidadeRegistros));
    }

    private void enviar(EventoLog registro) {
        String instante = registro.dataHora().toString().replace(":", "-");
        String identificador = UUID.randomUUID().toString();
        String pasta = registro.idImportacao() == null
                ? "sem-importacao"
                : "importacao-" + registro.idImportacao();
        String chave = PREFIXO_LOGS + pasta + "/" + instante + "-" + identificador + ".json";

        try {
            s3.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(chave)
                            .contentType("application/json")
                            .build(),
                    software.amazon.awssdk.core.sync.RequestBody.fromBytes(
                            serializar(registro).getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (RuntimeException e) {
            LOGGER.error("Não foi possível enviar o log da etapa {} para o S3 (chave {}).",
                    registro.etapa(), chave, e);
        }
    }

    private static String serializar(EventoLog registro) {
        StringBuilder json = new StringBuilder("{");
        json.append("\"idImportacao\":")
                .append(registro.idImportacao() == null ? "null" : registro.idImportacao())
                .append(",\"etapa\":\"").append(escapar(registro.etapa()))
                .append("\",\"status\":\"").append(escapar(registro.status()))
                .append("\",\"dataHora\":\"").append(escapar(registro.dataHora().toString()))
                .append("\",\"arquivo\":")
                .append(registro.arquivo() == null ? "null" : "\"" + escapar(registro.arquivo()) + "\"")
                .append(",\"mensagem\":\"").append(escapar(registro.mensagem())).append("\"");

        if (registro.quantidadeRegistros() != null) {
            json.append(",\"quantidadeRegistros\":").append(registro.quantidadeRegistros());
        }

        return json.append("}").toString();
    }

    private static String escapar(String valor) {
        StringBuilder escapado = new StringBuilder();
        for (int i = 0; i < valor.length(); i++) {
            char caractere = valor.charAt(i);
            switch (caractere) {
                case '"' -> escapado.append("\\\"");
                case '\\' -> escapado.append("\\\\");
                case '\b' -> escapado.append("\\b");
                case '\f' -> escapado.append("\\f");
                case '\n' -> escapado.append("\\n");
                case '\r' -> escapado.append("\\r");
                case '\t' -> escapado.append("\\t");
                default -> {
                    if (caractere < 0x20) {
                        escapado.append(String.format("\\u%04x", (int) caractere));
                    } else {
                        escapado.append(caractere);
                    }
                }
            }
        }
        return escapado.toString();
    }

    @Override
    public void close() {
        try {
            s3.close();
        } catch (RuntimeException e) {
            LOGGER.error("Falha ao fechar o cliente de logs do S3.", e);
        }
    }

    private record EventoLog(Integer idImportacao, String etapa, String status, Instant dataHora,
                             String arquivo, String mensagem, Integer quantidadeRegistros) {
    }

    public final class ContextoImportacao {
        private final String arquivo;
        private final List<EventoLog> pendentes = new ArrayList<>();
        private Integer idImportacao;
        private boolean finalizado;

        private ContextoImportacao(String arquivo) {
            this.arquivo = arquivo;
        }

        public void registrar(String etapa, String status, String mensagem, Integer quantidadeRegistros) {
            if (finalizado) {
                throw new IllegalStateException("O contexto de logs da importação já foi finalizado.");
            }
            EventoLog registro = new EventoLog(
                    idImportacao, etapa, status, Instant.now(), arquivo, mensagem, quantidadeRegistros
            );
            if (idImportacao == null) {
                pendentes.add(registro);
            } else {
                enviar(registro);
            }
        }

        public void definirIdImportacao(Integer id) {
            if (id == null) {
                return;
            }
            if (idImportacao != null && !idImportacao.equals(id)) {
                throw new IllegalStateException("O ID da importação não pode ser substituído.");
            }
            idImportacao = id;
            for (EventoLog registro : pendentes) {
                enviar(new EventoLog(
                        idImportacao, registro.etapa(), registro.status(), registro.dataHora(),
                        registro.arquivo(), registro.mensagem(), registro.quantidadeRegistros()
                ));
            }
            pendentes.clear();
        }

        public void finalizar() {
            if (finalizado) {
                return;
            }
            for (EventoLog registro : pendentes) {
                enviar(registro);
            }
            pendentes.clear();
            finalizado = true;
        }
    }
}
