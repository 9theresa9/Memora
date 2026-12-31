package com.jianzhang.journal.media.adapter.storage;

import com.jianzhang.journal.media.port.PhotoStorage;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** S3 is opt-in. The default configuration opens no external object-storage connection. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="journal.photos.backend",havingValue="s3")
class S3PhotoConfiguration {
    @Bean(destroyMethod="close")
    S3Client photoS3Client(@Value("${journal.photos.s3.endpoint:}") String endpoint,
                           @Value("${journal.photos.s3.region:us-east-1}") String region,
                           @Value("${journal.photos.s3.access-key:}") String access,
                           @Value("${journal.photos.s3.secret-key:}") String secret){
        URI uri=URI.create(endpoint);
        if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getQuery()!=null||
            (!"https".equals(uri.getScheme())&&!("http".equals(uri.getScheme())&&LOOPBACK_HOSTS.contains(uri.getHost()))))
            throw new IllegalArgumentException("S3 requires an HTTPS endpoint (localhost HTTP is for isolated testing only)");
        if(access.isBlank()||secret.isBlank()||region.isBlank())throw new IllegalArgumentException("S3 requires explicit scoped credentials and region");
        return S3Client.builder().endpointOverride(uri).forcePathStyle(true).region(Region.of(region))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(access,secret)))
            .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30)).apiCallAttemptTimeout(Duration.ofSeconds(10))).build();
    }
    private static final java.util.Set<String> LOOPBACK_HOSTS=java.util.Set.of("localhost","127.0.0.1","[::1]");
    @Bean PhotoStorage photoObjectStorage(S3Client photoS3Client,
       @Value("${journal.photos.s3.bucket:}") String bucket,
       @Value("${journal.photos.s3.prefix:journal}") String prefix,
       @Value("${journal.photos.quota-bytes:10737418240}") long quota){
        return new S3PhotoStorage(photoS3Client,bucket,prefix,quota);
    }
}
