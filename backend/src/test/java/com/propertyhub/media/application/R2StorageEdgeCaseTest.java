package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

/** T-034 QA: R2 delete paging, partial failures and blank R2 settings. */
class R2StorageEdgeCaseTest {

  private final S3Client client = mock(S3Client.class);
  private final R2Storage storage = new R2Storage(client, "media-bucket");

  @Test
  void deleteAllFollowsEveryListingPage() {
    when(client.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
        .thenAnswer(inv -> new ListObjectsV2Iterable(client, inv.getArgument(0)));
    when(client.listObjectsV2(
            argThat((ListObjectsV2Request r) -> r != null && r.continuationToken() == null)))
        .thenReturn(
            ListObjectsV2Response.builder()
                .contents(S3Object.builder().key("2026/12/A/thumb.jpg").build())
                .isTruncated(true)
                .nextContinuationToken("page2")
                .build());
    when(client.listObjectsV2(
            argThat(
                (ListObjectsV2Request r) -> r != null && "page2".equals(r.continuationToken()))))
        .thenReturn(
            ListObjectsV2Response.builder()
                .contents(S3Object.builder().key("2026/12/A/large.jpg").build())
                .isTruncated(false)
                .build());

    storage.deleteAll("2026/12/A/");

    ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
    verify(client, times(2)).deleteObject(delete.capture());
    assertThat(delete.getAllValues())
        .extracting(DeleteObjectRequest::key)
        .containsExactly("2026/12/A/thumb.jpg", "2026/12/A/large.jpg");
    assertThat(delete.getAllValues()).allMatch(r -> r.bucket().equals("media-bucket"));
  }

  @Test
  void oneFailedDeleteDoesNotStopTheOthers() {
    when(client.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
        .thenAnswer(inv -> new ListObjectsV2Iterable(client, inv.getArgument(0)));
    when(client.listObjectsV2(any(ListObjectsV2Request.class)))
        .thenReturn(
            ListObjectsV2Response.builder()
                .contents(
                    S3Object.builder().key("2026/12/A/thumb.jpg").build(),
                    S3Object.builder().key("2026/12/A/card.jpg").build())
                .isTruncated(false)
                .build());
    when(client.deleteObject(
            argThat((DeleteObjectRequest r) -> r != null && r.key().endsWith("thumb.jpg"))))
        .thenThrow(S3Exception.builder().statusCode(500).message("x").build());

    storage.deleteAll("2026/12/A");

    verify(client)
        .deleteObject(
            argThat((DeleteObjectRequest r) -> r != null && r.key().endsWith("card.jpg")));
  }

  @Test
  void whitespaceOnlySettingsCountAsMissing() {
    R2Properties blank = new R2Properties("  ", null, " ", "\t", " ");
    assertThatThrownBy(blank::requireComplete)
        .hasMessageContaining("R2_ACCOUNT_ID")
        .hasMessageContaining("R2_ACCESS_KEY_ID")
        .hasMessageContaining("R2_SECRET_ACCESS_KEY")
        .hasMessageContaining("R2_MEDIA_BUCKET");
  }

  @Test
  void explicitEndpointReplacesTheAccountIdAndToStringHidesCredentials() {
    R2Properties custom =
        new R2Properties(null, " https://eu.r2.example ", "key-id-x", "secret-x", "b");
    custom.requireComplete();
    assertThat(custom.endpointUri()).hasToString("https://eu.r2.example");
    assertThat(custom.toString()).doesNotContain("key-id-x").doesNotContain("secret-x");
    assertThat(new R2Properties(null, null, null, null, null).toString()).doesNotContain("null.r2");
  }
}
