package br.com.code_squad;

import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.util.List;
import java.util.Locale;

public class ClienteS3 implements AutoCloseable {

    private static final String PREFIXO_ADICIONADO = "ADICIONADO_";
    private static final String PREFIXO_PROCESSADOS = "processados/";

    private final String bucket;
    private final S3Client s3;

    public ClienteS3() {
        String bucketConfigurado = System.getenv("BUCKET_SUJO");
        this.bucket = bucketConfigurado == null || bucketConfigurado.isBlank()
                ? "bucket.sujo"
                : bucketConfigurado;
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
        return s3.listObjectsV2Paginator(ListObjectsV2Request.builder()
                        .bucket(bucket)
                        .build())
                .contents()
                .stream()
                .filter(objeto -> objeto.key().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
                .filter(objeto -> !objeto.key().startsWith(PREFIXO_ADICIONADO))
                .filter(objeto -> !objeto.key().startsWith(PREFIXO_PROCESSADOS))
                .toList();
    }

    public ResponseInputStream<GetObjectResponse> abrirObjeto(String chave) {
        return s3.getObject(GetObjectRequest.builder()
                .bucket(bucket)
                .key(chave)
                .build());
    }

    public void renomearObjetoComoAdicionado(String chave) {
        String chaveDestino = PREFIXO_ADICIONADO + chave;
        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucket)
                .sourceKey(chave)
                .destinationBucket(bucket)
                .destinationKey(chaveDestino)
                .build());
        s3.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(chave)
                .build());
    }

    @Override
    public void close() {
        s3.close();
    }
}
