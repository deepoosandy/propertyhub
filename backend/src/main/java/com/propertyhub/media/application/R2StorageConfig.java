package com.propertyhub.media.application;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * {@code app.media.storage=r2} (staging/prod default): media in Cloudflare R2. Startup fails when
 * an R2 variable is missing. The client never reads AWS env vars, profiles or instance metadata.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.media.storage", havingValue = "r2")
@EnableConfigurationProperties(R2Properties.class)
class R2StorageConfig {

  private static final Logger log = LoggerFactory.getLogger(R2StorageConfig.class);

  @Bean(destroyMethod = "close")
  S3Client r2Client(R2Properties properties) {
    return buildClient(properties);
  }

  @Bean
  R2Storage r2Storage(S3Client r2Client, R2Properties properties) {
    log.info("event=media_storage backend=r2 {}", properties);
    return new R2Storage(r2Client, properties.bucket().strip());
  }

  static S3Client buildClient(R2Properties properties) {
    properties.requireComplete();
    return S3Client.builder()
        .endpointOverride(properties.endpointUri())
        // R2 uses the region "auto"; path-style keeps the bucket out of the TLS host name.
        .region(Region.of("auto"))
        .forcePathStyle(true)
        // SDK >= 2.30 adds CRC trailers (aws-chunked) by default, which R2 does not fully accept.
        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        .credentialsProvider(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(
                    properties.accessKeyId().strip(), properties.secretAccessKey().strip())))
        .httpClientBuilder(
            UrlConnectionHttpClient.builder()
                .connectionTimeout(Duration.ofSeconds(5))
                .socketTimeout(Duration.ofSeconds(30)))
        .overrideConfiguration(
            ClientOverrideConfiguration.builder().apiCallTimeout(Duration.ofSeconds(60)).build())
        .build();
  }
}
