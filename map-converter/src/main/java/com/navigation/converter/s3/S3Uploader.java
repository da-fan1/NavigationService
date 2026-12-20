package com.navigation.converter.s3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Uploads serialised {@link com.navigation.proto.NavigationGraph} bytes to
 * Amazon S3.
 *
 * <p><b>Milestone 2 TODO</b>: implement {@link #upload} and {@link #verifyBucketAccess}.
 *
 * <p>Required IAM permissions: {@code s3:PutObject} on the output keys and
 * {@code s3:ListBucket} on the bucket (HeadBucket is authorised by
 * {@code s3:ListBucket}; there is no separate "s3:HeadBucket" IAM action).
 */
@Component
public class S3Uploader {

    private static final Logger log = LoggerFactory.getLogger(S3Uploader.class);

    /** Content-type for protobuf binary payloads. */
    private static final String CONTENT_TYPE_PROTOBUF = "application/x-protobuf";

    private final S3Client s3Client;

    public S3Uploader(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Upload raw bytes to S3 as a single synchronous PUT request.
     *
     * @param bucket  destination S3 bucket name
     * @param key     destination object key (e.g. {@code maps/lower-manhattan.pb})
     * @param payload serialised protobuf bytes to upload
     * @throws S3UploadException if the upload fails
     */
    public void upload(String bucket, String key, byte[] payload) {
        // Milestone 2 TODO: implement S3 upload.
        //
        // Skeleton to get you started:
        //
        //   log.info("Uploading {} bytes to s3://{}/{}", payload.length, bucket, key);
        //
        //   PutObjectRequest request = PutObjectRequest.builder()
        //       .bucket(bucket)
        //       .key(key)
        //       .contentType(CONTENT_TYPE_PROTOBUF)
        //       .contentLength((long) payload.length)
        //       .build();
        //
        //   try {
        //       var response = s3Client.putObject(request, RequestBody.fromBytes(payload));
        //       log.info("Upload complete. ETag: {}", response.eTag());
        //   } catch (S3Exception e) {
        //       throw new S3UploadException(
        //           "Failed to upload to s3://" + bucket + "/" + key, e);
        //   }

        throw new UnsupportedOperationException(
                "Milestone 2 TODO: implement S3Uploader.upload() – see the Javadoc for guidance");
    }

    /**
     * Verify that the target bucket exists and the configured credentials have
     * write access to it.  Called at task startup as a fail-fast preflight check.
     *
     * @param bucket bucket name to probe
     * @throws S3UploadException if the bucket is not accessible
     */
    public void verifyBucketAccess(String bucket) {
        // Milestone 2 TODO: implement bucket preflight check.
        //
        // Skeleton:
        //
        //   try {
        //       s3Client.headBucket(r -> r.bucket(bucket));
        //       log.info("S3 bucket '{}' is accessible", bucket);
        //   } catch (S3Exception e) {
        //       throw new S3UploadException(
        //           "Cannot access S3 bucket '" + bucket + "': " + e.getMessage(), e);
        //   }

        log.warn("verifyBucketAccess() not yet implemented – skipping preflight for '{}'", bucket);
    }

    // ── Exception type ────────────────────────────────────────────────────────

    /** Wraps S3 SDK errors as an unchecked exception. */
    public static class S3UploadException extends RuntimeException {
        public S3UploadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
