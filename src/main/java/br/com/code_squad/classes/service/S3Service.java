package br.com.code_squad.classes.service;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.util.List;

public class S3Service implements AutoCloseable {

    private final S3Client s3;

    public S3Service(String regiao) {
        this.s3 = S3Client.builder()
                .region(Region.of(regiao))
                .build();
    }

    public InputStream abrir(String bucket, String chave) {
        return s3.getObject(GetObjectRequest.builder()
                .bucket(bucket)
                .key(chave)
                .build());
    }

    public List<String> listarXlsx(String bucket, String prefixo) {
        var req = ListObjectsV2Request.builder().bucket(bucket).prefix(prefixo).build();
        return s3.listObjectsV2Paginator(req).contents().stream()
                .map(S3Object::key)
                .filter(k -> k.endsWith(".xlsx"))
                .toList();
    }

    @Override
    public void close() {
        s3.close();
    }
}
