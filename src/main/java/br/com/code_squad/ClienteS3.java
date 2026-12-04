package br.com.code_squad;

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

import java.util.List;
import java.util.Locale;

public class ClienteS3 implements AutoCloseable {

    private final String bucketSujo;
    private final String bucketLimpo;
    private final S3Client s3;

    public ClienteS3() {
        this.bucketSujo = bucketObrigatorio("S3_BUCKET_SUJO");
        this.bucketLimpo = bucketObrigatorio("S3_BUCKET_LIMPO");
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
                        .bucket(bucketSujo)
                        .build())
                .contents()
                .stream()
                .filter(objeto -> !objeto.key().contains("/"))
                .filter(objeto -> objeto.key().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
                .toList();
    }

    public ResponseInputStream<GetObjectResponse> abrirObjeto(String chave) {
        return s3.getObject(GetObjectRequest.builder()
                .bucket(bucketSujo)
                .key(chave)
                .build());
    }

    public int obterFkUsuario(String chave) {
        String idUsuario = s3.headObject(HeadObjectRequest.builder()
                        .bucket(bucketSujo)
                        .key(chave)
                        .build())
                .metadata()
                .get("idusuario");
        if (idUsuario == null) {
            return 1;
        }
        try {
            return Integer.parseInt(idUsuario);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "O metadado S3 \"idusuario\" deve conter um número inteiro.", e
            );
        }
    }

    public void moverParaBucketLimpo(String chave) {
        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucketSujo)
                .sourceKey(chave)
                .destinationBucket(bucketLimpo)
                .destinationKey(chave)
                .build());
        s3.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucketSujo)
                .key(chave)
                .build());
    }

    private static String bucketObrigatorio(String variavel) {
        String bucket = System.getenv(variavel);
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("A variável de ambiente " + variavel + " é obrigatória.");
        }
        return bucket;
    }

    @Override
    public void close() {
        s3.close();
    }
}
