
package br.com.code_squad;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.code_squad.classes.service.ImportacaoResultado;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

public class ClienteS3 implements AutoCloseable {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String TIPO_XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final String bucketSujo;
    private final String bucketLimpo;
    private final S3Client s3;

    public ClienteS3() {
        this.bucketSujo = bucketSujo();
        this.bucketLimpo = bucketLimpo();

        String regiaoConfigurada = System.getenv("AWS_REGION");

        Region regiao = regiaoConfigurada == null || regiaoConfigurada.isBlank()
                ? Region.US_EAST_1
                : Region.of(regiaoConfigurada);

        this.s3 = S3Client.builder()
                .credentialsProvider(DefaultCredentialsProvider.create())
                .region(regiao)
                .build();
    }

    public List<S3Object> listarPlanilhas() {
        return s3.listObjectsV2Paginator(
                        ListObjectsV2Request.builder()
                                .bucket(bucketSujo)
                                .build())
                .contents()
                .stream()
                .filter(objeto -> !objeto.key().contains("/"))
                .filter(objeto -> objeto.key()
                        .toLowerCase(Locale.ROOT)
                        .endsWith(".xlsx"))
                .toList();
    }

    public ResponseInputStream<GetObjectResponse> abrirObjeto(String chave) {
        return s3.getObject(
                GetObjectRequest.builder()
                        .bucket(bucketSujo)
                        .key(chave)
                        .build());
    }

    public Map<String, String> obterMetadados(String chave) {
        Map<String, String> metadados = s3.headObject(
                        HeadObjectRequest.builder()
                                .bucket(bucketSujo)
                                .key(chave)
                                .build())
                .metadata();

        if (metadados == null || metadados.isEmpty()) {
            return Map.of();
        }

        Map<String, String> normalizado = new HashMap<>();

        metadados.forEach((chaveMetadata, valor) ->
                normalizado.put(
                        chaveMetadata.toLowerCase(Locale.ROOT),
                        valor));

        return normalizado;
    }

    public String moverParaBucketLimpo(String chave) {
        return moverParaBucketLimpo(chave, null);
    }

    public String moverParaBucketLimpo(String chave, Integer idImportacao) {

        HeadObjectResponse origem = s3.headObject(
                HeadObjectRequest.builder()
                        .bucket(bucketSujo)
                        .key(chave)
                        .build());

        byte[] conteudoOrigem = s3.getObjectAsBytes(
                GetObjectRequest.builder()
                        .bucket(bucketSujo)
                        .key(chave)
                        .build())
                .asByteArray();

        if (origem.contentLength() != null
                && origem.contentLength() != conteudoOrigem.length) {
            throw new IllegalStateException(
                    "O tamanho do arquivo de origem mudou durante a leitura.");
        }

        String chaveDestino = chave;

        String tipoConteudo = origem.contentType() == null
                ? TIPO_XLSX
                : origem.contentType();

        Map<String, String> metadadosOrigem =
                normalizarMetadados(origem.metadata());

        HeadObjectResponse destinoExistente =
                obterDestinoSeExiste(chaveDestino);

        if (destinoExistente == null) {

            PutObjectRequest.Builder requisicao =
                    PutObjectRequest.builder()
                            .bucket(bucketLimpo)
                            .key(chaveDestino)
                            .contentType(tipoConteudo)
                            .metadata(metadadosOrigem)
                            .overrideConfiguration(configuracao ->
                                    configuracao.putHeader(
                                            "If-None-Match", "*"));

            try {
                s3.putObject(
                        requisicao.build(),
                        RequestBody.fromBytes(conteudoOrigem));

            } catch (S3Exception e) {
                if (e.statusCode() != 409 && e.statusCode() != 412) {
                    throw e;
                }
            }
        }

        confirmarDestino(
                chaveDestino,
                tipoConteudo,
                metadadosOrigem,
                conteudoOrigem);

        apagarDoBucketDeEntrada(chave);

        return chaveDestino;
    }

    private HeadObjectResponse obterDestinoSeExiste(String chaveDestino) {
        try {
            return s3.headObject(
                    HeadObjectRequest.builder()
                            .bucket(bucketLimpo)
                            .key(chaveDestino)
                            .build());

        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return null;
            }
            throw e;
        }
    }

    private void confirmarDestino(
            String chaveDestino,
            String tipoConteudo,
            Map<String, String> metadadosOrigem,
            byte[] conteudoOrigem) {

        HeadObjectResponse destino =
                obterDestinoSeExiste(chaveDestino);

        if (destino == null) {
            throw new IllegalStateException(
                    "O arquivo arquivado nao foi encontrado.");
        }

        Map<String, String> metadadosDestino =
                normalizarMetadados(destino.metadata());

        if (!Objects.equals(
                    destino.contentLength(),
                    (long) conteudoOrigem.length)
                || !Objects.equals(
                    destino.contentType(),
                    tipoConteudo)
                || !metadadosDestino.equals(metadadosOrigem)) {

            throw new IllegalStateException(
                    "Ja existe um arquivo diferente com o mesmo nome no bucket de saida.");
        }

        byte[] conteudoDestino = s3.getObjectAsBytes(
                GetObjectRequest.builder()
                        .bucket(bucketLimpo)
                        .key(chaveDestino)
                        .build())
                .asByteArray();

        if (!Arrays.equals(conteudoOrigem, conteudoDestino)) {
            throw new IllegalStateException(
                    "Ja existe um arquivo diferente com o mesmo nome no bucket de saida.");
        }
    }

        private Map<String, String> normalizarMetadados(
            Map<String, String> metadados) {

                if (metadados == null || metadados.isEmpty()) {
                return Map.of();
                }

                Map<String, String> normalizados = new HashMap<>();

                metadados.forEach((chaveMetadata, valor) ->
                        normalizados.put(
                                chaveMetadata.toLowerCase(Locale.ROOT),
                                valor));

                return normalizados;
        }

        public void gravarResultadoImportacao(
                ImportacaoResultado resultado) {

                StringBuilder json = new StringBuilder();

                json.append("{\n")
                        .append("  \"id\": ")
                        .append(resultado.idImportacao())
                        .append(",\n")
                        .append("  \"data\": \"")
                        .append(LocalDate.now())
                        .append("\",\n")
                        .append("  \"quantidadePorTabela\": {\n");

                int contador = 0;
                int total = resultado.quantidadePorTabela().size();

                for (Map.Entry<String, Integer> entrada :
                        resultado.quantidadePorTabela().entrySet()) {

                json.append("    \"")
                        .append(entrada.getKey())
                        .append("\": ")
                        .append(entrada.getValue());

                if (++contador < total) {
                        json.append(",");
                }

                json.append("\n");
                }

                json.append("  }\n")
                        .append("}");

                String chave = "Dados/importacao-"
                        + resultado.idImportacao() + ".json";

                s3.putObject(
                        PutObjectRequest.builder()
                                .bucket(bucketLimpo)
                                .key(chave)
                                .contentType("application/json")
                                .build(),
                        RequestBody.fromString(
                                json.toString(),
                                StandardCharsets.UTF_8));
        }

        public void registrarStatus(
                String idStatus,
                String etapa,
                String status,
                String detalhe) {

                String chave = "Status/registro-" + idStatus + ".json";

                Map<String, Object> registro = lerStatus(chave);

                registro.put("id", idStatus);
                registro.putIfAbsent("arquivo", "");
                registro.putIfAbsent("chegada", "");
                registro.putIfAbsent("conversao", "");
                registro.putIfAbsent("limpeza", "");
                registro.putIfAbsent("extracao", "");
                registro.putIfAbsent("importado", "");
                registro.putIfAbsent("apagado", "");
                registro.putIfAbsent("tentativasMysql", 0);

                String resultado = status.equals("OK") ? "✓" : "✗";

                switch (etapa) {
                case "ARQUIVO" -> registro.put("arquivo", detalhe);
                case "XLSX" -> registro.put("conversao", resultado);
                case "LIMPO" -> registro.put("limpeza", resultado);
                case "EXTRACAO" -> registro.put("extracao", resultado);
                case "MYSQL" -> { 
                                registro.put("importado", resultado);

                                if (status.equals("ERRO")) {
                                        int tentativas = ((Number) registro.get("tentativasMysql")).intValue();
                                        registro.put("tentativasMysql", tentativas + 1);
                                }
                        }
                }

                Map<String, Object> ordenado = new LinkedHashMap<>();

                ordenado.put("id", registro.get("id"));
                ordenado.put("data", LocalDate.now().toString());
                ordenado.put("arquivo", registro.get("arquivo"));

                registro.forEach((campo, valor) -> {
                if (!campo.equals("arquivo")
                        && !campo.equals("id")
                        && !campo.equals("data")) {
                        ordenado.put(campo, valor);
                }
                });

                try {
                s3.putObject(
                        PutObjectRequest.builder()
                                .bucket(bucketLimpo)
                                .key(chave)
                                .contentType("application/json")
                                .build(),
                        RequestBody.fromString(
                                objectMapper.writerWithDefaultPrettyPrinter()
                                        .writeValueAsString(ordenado),
                                StandardCharsets.UTF_8));

                } catch (Exception e) {
                throw new IllegalStateException(
                        "Falha ao gravar status no S3.", e);
                }
        }

        public int contarTentativasMysql(String idStatus) {
                Map<String, Object> registro =
                        lerStatus("Status/registro-" + idStatus + ".json");

                Object valor = registro.get("tentativasMysql");

                return valor instanceof Number
                        ? ((Number) valor).intValue()
                        : 0;
        }

        public boolean importacaoConcluida(String idStatus) {
                Map<String, Object> registro =
                        lerStatus("Status/registro-" + idStatus + ".json");

                return "✓".equals(registro.get("importado"));
        }

        public Integer obterIdImportacao(String idStatus) {
        Map<String, Object> registro =
                lerStatus("Status/registro-" + idStatus + ".json");

        Object valor = registro.get("id");

        if (valor instanceof Number) {
                return ((Number) valor).intValue();
        }

        return null;
        }

        private Map<String, Object> lerStatus(String chave) {
                try {
                String json = s3.getObjectAsBytes(
                        GetObjectRequest.builder()
                                .bucket(bucketLimpo)
                                .key(chave)
                                .build())
                        .asUtf8String();

                return objectMapper.readValue(
                        json,
                        new TypeReference<LinkedHashMap<String, Object>>() {});

                } catch (S3Exception e) {
                if (e.statusCode() == 404) {
                        return new LinkedHashMap<>();
                }
                throw e;

                } catch (Exception e) {
                throw new IllegalStateException(
                        "Falha ao ler status no S3.", e);
                }
        }

        public void apagarDoBucketDeEntrada(String chave) {
                s3.deleteObject(
                        DeleteObjectRequest.builder()
                                .bucket(bucketSujo)
                                .key(chave)
                                .build());
        }

        private static String bucketSujo() {
                String bucket = System.getenv("S3_BUCKET_SUJO");

                if (bucket == null || bucket.isBlank()) {
                bucket = System.getenv("BUCKET_SUJO");
                }

                validarBuckets(bucket, false);
                return bucket;
        }

    private static String bucketLimpo() {
        String bucket = System.getenv("S3_BUCKET_LIMPO");

        if (bucket == null || bucket.isBlank()) {
            bucket = System.getenv("BUCKET_LIMPO");
        }

        validarBuckets(bucket, true);
        return bucket;
    }

    private static void validarBuckets(
            String bucket,
            boolean limpo) {

        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException(
                    limpo
                            ? "Configure S3_BUCKET_LIMPO ou BUCKET_LIMPO."
                            : "Configure S3_BUCKET_SUJO ou BUCKET_SUJO.");
        }
    }

    @Override
    public void close() {
        s3.close();
    }
}
