package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

class R2StorageTest {

  private final S3Client client = mock(S3Client.class);
  private final R2Storage storage = new R2Storage(client, "media-bucket");

  @Test
  void writeSetsBucketKeyContentTypeAndLongCache() {
    storage.write("2026/12/ABC/card.jpg", new byte[] {1, 2, 3});

    ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
    verify(client).putObject(request.capture(), any(RequestBody.class));
    assertThat(request.getValue().bucket()).isEqualTo("media-bucket");
    assertThat(request.getValue().key()).isEqualTo("2026/12/ABC/card.jpg");
    assertThat(request.getValue().contentType()).isEqualTo("image/jpeg");
    assertThat(request.getValue().cacheControl()).isEqualTo("public, max-age=31536000, immutable");
    assertThat(request.getValue().contentLength()).isEqualTo(3L);
  }

  @Test
  void writeFailureIsWrappedWithoutDetailsInTheMessage() {
    when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
        .thenThrow(S3Exception.builder().message("denied").statusCode(403).build());

    assertThatThrownBy(() -> storage.write("2026/12/ABC/card.jpg", new byte[] {1}))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Could not store media file");
  }

  @Test
  void deleteAllRemovesEveryObjectUnderTheFolder() {
    stubListing(
        S3Object.builder().key("2026/12/ABC/thumb.jpg").build(),
        S3Object.builder().key("2026/12/ABC/large.jpg").build());

    storage.deleteAll("2026/12/ABC");

    ArgumentCaptor<ListObjectsV2Request> list = ArgumentCaptor.forClass(ListObjectsV2Request.class);
    verify(client).listObjectsV2(list.capture());
    assertThat(list.getValue().prefix()).isEqualTo("2026/12/ABC/");
    ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
    verify(client, times(2)).deleteObject(delete.capture());
    assertThat(delete.getAllValues())
        .extracting(DeleteObjectRequest::key)
        .containsExactly("2026/12/ABC/thumb.jpg", "2026/12/ABC/large.jpg");
  }

  @Test
  void deleteAllIsBestEffort() {
    when(client.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
        .thenThrow(S3Exception.builder().message("down").statusCode(500).build());

    storage.deleteAll("2026/12/ABC");

    verify(client, never()).deleteObject(any(DeleteObjectRequest.class));
  }

  @Test
  void rejectsPathsOutsideRelativeKeys() {
    for (String path : new String[] {"", "/abs/x.jpg", "a/../b.jpg", "..", "a\\b.jpg"}) {
      assertThatThrownBy(() -> storage.write(path, new byte[] {1}))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> storage.deleteAll("../x"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void contentTypeFollowsTheExtension() {
    assertThat(R2Storage.contentType("a/b.JPG")).isEqualTo("image/jpeg");
    assertThat(R2Storage.contentType("a/b.png")).isEqualTo("image/png");
    assertThat(R2Storage.contentType("a/b.webp")).isEqualTo("image/webp");
    assertThat(R2Storage.contentType("a/b.bin")).isEqualTo("application/octet-stream");
  }

  private void stubListing(S3Object... objects) {
    when(client.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
        .thenAnswer(inv -> new ListObjectsV2Iterable(client, inv.getArgument(0)));
    when(client.listObjectsV2(any(ListObjectsV2Request.class)))
        .thenReturn(ListObjectsV2Response.builder().contents(objects).isTruncated(false).build());
  }
}
