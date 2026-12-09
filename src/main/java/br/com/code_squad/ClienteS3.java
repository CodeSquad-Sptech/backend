package br.com.code_squad;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;

public class ClienteS3 implements AutoCloseable {

    private final String bucketSujo;
    private final String prefixoPendente;
    private final S3Client s3;

    public ClienteS3() {
        this.bucketSujo = bucketSujo();
        this.prefixoPendente = prefixoPendente();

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
                .filter(objeto -> objeto.key().startsWith(prefixoPendente + " "))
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
                normalizado.put(chaveMetadata.toLowerCase(Locale.ROOT), valor));
        return normalizado;
    }

   public void apagarDoBucketDeEntrada(String chave) {
    s3.deleteObject(
            DeleteObjectRequest.builder()
                    .bucket(bucketSujo)
                    .key(chave)
                    .build());
}

public void finalizarArquivo(String chave) {

    if (!chave.startsWith(prefixoPendente + " ")) {
        throw new IllegalArgumentException("Arquivo não está pendente.");
    }

    String novaChave = "FINALIZADO -" 
            + chave.substring(prefixoPendente.length());

    s3.copyObject(
            CopyObjectRequest.builder()
                    .sourceBucket(bucketSujo)
                    .sourceKey(chave)
                    .destinationBucket(bucketSujo)
                    .destinationKey(novaChave)
                    .build());

    s3.headObject(
            HeadObjectRequest.builder()
                    .bucket(bucketSujo)
                    .key(novaChave)
                    .build());

    apagarDoBucketDeEntrada(chave);
}

    private static String bucketSujo() {
        String bucket = System.getenv("S3_BUCKET_SUJO");

        if (bucket == null || bucket.isBlank()) {
            bucket = System.getenv("BUCKET_SUJO");
        }

        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException(
                    "Configure S3_BUCKET_SUJO ou BUCKET_SUJO.");
        }
        return bucket;
    }

    private static String prefixoPendente() {
        String prefixo = System.getenv("PREFIXO_ARQUIVO_PENDENTE");
        return prefixo == null || prefixo.isBlank() ? "PENDENTE -" : prefixo;
    }

    @Override
    public void close() {
        s3.close();
    }
}
