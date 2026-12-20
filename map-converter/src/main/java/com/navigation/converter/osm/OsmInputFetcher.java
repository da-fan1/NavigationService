package com.navigation.converter.osm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;

import java.nio.file.Path;

/**
 * Makes the OSM input available as a local file.
 *
 * <p>{@code CONVERTER_OSM_INPUT_PATH} may contain the placeholder {@code {region}},
 * which is replaced with the resolved region name, e.g.
 * {@code s3://my-bucket/raw/{region}.osm} → {@code s3://my-bucket/raw/sf-downtown.osm}.
 *
 * <ul>
 *   <li>A plain path (e.g. {@code /data/input.osm}) is used as-is – this is how the
 *       local Docker run and the single-city Kubernetes Job work.</li>
 *   <li>An {@code s3://bucket/key} URI is downloaded to a temporary local file first –
 *       this is how every Pod of the Indexed Job gets its own city.</li>
 * </ul>
 *
 * <p><b>Milestone 3 TODO</b>: implement {@link #downloadFromS3(String, String)}.
 */
@Component
public class OsmInputFetcher {

    private static final Logger log = LoggerFactory.getLogger(OsmInputFetcher.class);

    private final S3Client s3Client;

    public OsmInputFetcher(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    /**
     * @param location   value of {@code CONVERTER_OSM_INPUT_PATH} (may contain {@code {region}})
     * @param regionName resolved region name
     * @return path of a readable local {@code .osm} file
     */
    public Path fetch(String location, String regionName) {
        String resolved = location.replace("{region}", regionName);
        if (resolved.startsWith("s3://")) {
            return downloadFromS3(resolved, regionName);
        }
        return Path.of(resolved);
    }

    /**
     * Download {@code s3Uri} to a local temporary file and return its path.
     *
     * <p>Suggested steps:
     * <pre>
     * 1. Split "s3://bucket/some/key.osm" into bucket = "bucket" and key = "some/key.osm".
     *    Throw OsmConversionException if either part is empty.
     * 2. Create a temp directory (Files.createTempDirectory) and target file
     *    "&lt;regionName&gt;.osm" inside it.  The file name must end in ".osm" –
     *    OsmToGraphConverter rejects anything else.
     * 3. Download with the AWS SDK:
     *      s3Client.getObject(r -> r.bucket(bucket).key(key), target);
     *    (needs s3:GetObject on the object).
     * 4. Log the downloaded size and return the target path.
     * 5. Wrap S3Exception / IOException in OsmConversionException so the Pod
     *    exits with code 1 and a readable error.
     * </pre>
     */
    Path downloadFromS3(String s3Uri, String regionName) {
        // Milestone 3 TODO: implement as described in the Javadoc above.
        throw new UnsupportedOperationException(
                "Milestone 3 TODO: implement OsmInputFetcher.downloadFromS3() to read " + s3Uri);
    }
}
