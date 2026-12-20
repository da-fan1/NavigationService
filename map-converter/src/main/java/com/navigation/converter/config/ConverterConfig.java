package com.navigation.converter.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * All task configuration is injected via environment variables so that this
 * container can be driven as a Kubernetes Job without config-file mounts.
 *
 * <p>Mapping from environment variable to Spring property (Spring auto-converts
 * {@code UPPER_SNAKE_CASE} → {@code lower.kebab.case}):
 *
 * <pre>
 * CONVERTER_REGION_NAME        → converter.region-name        (single-region mode)
 * CONVERTER_REGIONS_FILE       → converter.regions-file       (Indexed Job mode)
 * CONVERTER_OSM_INPUT_PATH     → converter.osm-input-path
 * CONVERTER_S3_BUCKET          → converter.s3-bucket
 * CONVERTER_S3_OUTPUT_PREFIX   → converter.s3-output-prefix   (default: maps/)
 * CONVERTER_AWS_REGION         → converter.aws-region         (default: us-east-1)
 * CONVERTER_S3_ENDPOINT_URL    → converter.s3-endpoint-url    (optional)
 * </pre>
 *
 * <p>Exactly one of {@code CONVERTER_REGION_NAME} / {@code CONVERTER_REGIONS_FILE}
 * is expected; see {@link com.navigation.converter.task.RegionResolver}.
 */
@Validated
@ConfigurationProperties(prefix = "converter")
public class ConverterConfig {

    /**
     * Name of the region being processed (used in the S3 object key).
     * Leave empty when {@link #regionsFile} is used.
     */
    private String regionName;

    /**
     * Path to a file with one region name per line. Used by Kubernetes Indexed
     * Jobs, where each Pod picks the line matching its {@code JOB_COMPLETION_INDEX}.
     */
    private String regionsFile;

    /**
     * Location of the input OSM XML file: a path inside the container
     * (e.g. {@code /data/input.osm}) or an S3 URI (e.g. {@code s3://bucket/raw/{region}.osm}).
     * The placeholder {@code {region}} is replaced with the resolved region name.
     */
    @NotBlank
    private String osmInputPath;

    /** Name of the S3 bucket where the converted graph will be uploaded. */
    @NotBlank
    private String s3Bucket;

    /**
     * S3 key prefix for the output object.
     * The final key will be {@code <prefix><regionName>/<version>.pb}.
     * Default: {@code maps/}
     */
    private String s3OutputPrefix = "maps/";

    /** AWS region used to create the S3 client. Default: {@code us-east-1}. */
    private String awsRegion = "us-east-1";

    /**
     * Optional custom S3 endpoint URL for S3-compatible services.
     * Leave blank to use the standard AWS endpoint.
     */
    private String s3EndpointUrl;

    // ── Derived helpers ───────────────────────────────────────────────────────

    private static final java.time.format.DateTimeFormatter VERSION_FORMAT =
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                    .withZone(java.time.ZoneOffset.UTC);

    /**
     * The versioned S3 object key for one conversion run:
     * {@code <s3OutputPrefix><region>/<yyyyMMdd'T'HHmmss'Z'>.pb}
     *
     * <p>Every run writes a new object, so all previously produced graphs are
     * kept. The UTC timestamp sorts lexicographically, so the latest version
     * of a region is simply the last key under {@code <prefix><region>/}.
     *
     * @param region                resolved region name (see {@link com.navigation.converter.task.RegionResolver})
     * @param createdAtEpochSeconds build time of the graph (seconds since epoch)
     */
    public String s3OutputKey(String region, long createdAtEpochSeconds) {
        String version = VERSION_FORMAT.format(java.time.Instant.ofEpochSecond(createdAtEpochSeconds));
        return s3OutputPrefix + region + "/" + version + ".pb";
    }

    /** The S3 prefix under which all versions of a region are stored: {@code <s3OutputPrefix><region>/}. */
    public String s3RegionPrefix(String region) {
        return s3OutputPrefix + region + "/";
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public String getRegionName() { return regionName; }
    public void setRegionName(String regionName) { this.regionName = regionName; }

    public String getRegionsFile() { return regionsFile; }
    public void setRegionsFile(String regionsFile) { this.regionsFile = regionsFile; }

    public String getOsmInputPath() { return osmInputPath; }
    public void setOsmInputPath(String osmInputPath) { this.osmInputPath = osmInputPath; }

    public String getS3Bucket() { return s3Bucket; }
    public void setS3Bucket(String s3Bucket) { this.s3Bucket = s3Bucket; }

    public String getS3OutputPrefix() { return s3OutputPrefix; }
    public void setS3OutputPrefix(String s3OutputPrefix) { this.s3OutputPrefix = s3OutputPrefix; }

    public String getAwsRegion() { return awsRegion; }
    public void setAwsRegion(String awsRegion) { this.awsRegion = awsRegion; }

    public String getS3EndpointUrl() { return s3EndpointUrl; }
    public void setS3EndpointUrl(String s3EndpointUrl) { this.s3EndpointUrl = s3EndpointUrl; }
}
