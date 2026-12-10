package com.propertyhub.media.application;

import software.amazon.awssdk.services.s3.S3Client;

/** Test access to the production R2 client settings. */
public final class R2StorageTestClients {

  private R2StorageTestClients() {}

  public static S3Client build(R2Properties properties) {
    return R2StorageConfig.buildClient(properties);
  }
}
