package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** Storage selection by {@code app.media.storage} and the R2 fail-fast guard. */
class R2StorageConfigTest {

  private static final String SECRET = "test-only-r2-secret-value";

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(MediaConfig.class, LocalFileStorage.class, R2StorageConfig.class)
          .withPropertyValues(
              "app.media.max-file-size=10MB",
              "app.media.max-pixels=1000",
              "app.media.jpeg-quality=0.8",
              "app.media.variants.thumb=1",
              "app.media.variants.card=2",
              "app.media.variants.large=3",
              "app.media.storage-root=${java.io.tmpdir}/propertyhub-r2-config-test",
              "app.media.public-base-url=https://media.example.in/",
              "app.media.max-concurrent-processing=1",
              "app.media.processing-wait-timeout=1s",
              "app.media.upload-rate-limit.limit=1",
              "app.media.upload-rate-limit.window=1h");

  @Test
  void defaultsToLocalStorage() {
    runner.run(ctx -> {
      assertThat(ctx).hasNotFailed();
      assertThat(ctx.getBean(StoragePort.class)).isInstanceOf(LocalFileStorage.class);
      assertThat(ctx).doesNotHaveBean(R2Storage.class);
    });
  }

  @Test
  void r2WithAllVariablesUsesR2Storage() {
    runner
        .withPropertyValues(
            "app.media.storage=r2",
            "app.media.r2.account-id=0123456789abcdef0123456789abcdef",
            "app.media.r2.access-key-id=test-key-id",
            "app.media.r2.secret-access-key=" + SECRET,
            "app.media.r2.bucket=propertyhub-media")
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          assertThat(ctx.getBean(StoragePort.class)).isInstanceOf(R2Storage.class);
          assertThat(ctx).doesNotHaveBean(LocalFileStorage.class);
          assertThat(ctx.getBean(R2Properties.class).toString())
              .contains("https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com")
              .doesNotContain(SECRET)
              .doesNotContain("test-key-id");
        });
  }

  @Test
  void r2FailsFastNamingOnlyTheMissingVariables() {
    runner
        .withPropertyValues("app.media.storage=r2", "app.media.r2.secret-access-key=" + SECRET)
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          String message = rootMessage(ctx.getStartupFailure());
          assertThat(message)
              .contains("R2_ACCOUNT_ID", "R2_ACCESS_KEY_ID", "R2_MEDIA_BUCKET")
              .doesNotContain("R2_SECRET_ACCESS_KEY")
              .doesNotContain(SECRET);
        });
  }

  @Test
  void unknownStorageFailsFast() {
    runner
        .withPropertyValues("app.media.storage=s3")
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          assertThat(rootMessage(ctx.getStartupFailure())).contains("local or r2");
        });
  }

  @Test
  void stagingAndProdDefaultToLocalWithR2Optional() throws IOException {
    for (String file : new String[] {"application-staging.yml", "application-prod.yml"}) {
      PropertySource<?> yaml =
          new YamlPropertySourceLoader().load(file, new ClassPathResource(file)).getFirst();
      assertThat(yaml.getProperty("app.media.storage"))
          .as(file)
          .hasToString("${MEDIA_STORAGE:local}");
      assertThat(yaml.getProperty("app.media.r2.secret-access-key"))
          .as(file)
          .hasToString("${R2_SECRET_ACCESS_KEY:}");
      assertThat(yaml.getProperty("app.media.r2.bucket"))
          .as(file)
          .hasToString("${R2_MEDIA_BUCKET:}");
    }
  }

  private static String rootMessage(Throwable failure) {
    Throwable t = failure;
    while (t.getCause() != null) {
      t = t.getCause();
    }
    return t.getMessage();
  }
}
