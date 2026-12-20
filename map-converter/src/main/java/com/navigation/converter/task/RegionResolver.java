package com.navigation.converter.task;

import com.navigation.converter.config.ConverterConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides which region (city) this container instance should convert.
 *
 * <p>Two modes are supported:
 * <ol>
 *   <li><b>Single region</b> – {@code CONVERTER_REGION_NAME} is set (local Docker
 *       runs, single-city Kubernetes Job). The name is returned as-is.</li>
 *   <li><b>Indexed Job</b> – {@code CONVERTER_REGION_NAME} is empty and
 *       {@code CONVERTER_REGIONS_FILE} points at a file with one region name per
 *       line (mounted from a ConfigMap). Kubernetes injects
 *       {@code JOB_COMPLETION_INDEX} (0, 1, 2, …) into every Pod of an Indexed Job;
 *       the Pod converts the region on that line of the file.</li>
 * </ol>
 *
 * <p><b>Milestone 3 TODO</b>: implement {@link #resolveFromRegionsFile()}.
 */
@Component
public class RegionResolver {

    private final ConverterConfig config;

    /** Set by Kubernetes for Indexed Jobs; empty otherwise. */
    private final String jobCompletionIndex;

    public RegionResolver(ConverterConfig config,
                          @Value("${JOB_COMPLETION_INDEX:}") String jobCompletionIndex) {
        this.config = config;
        this.jobCompletionIndex = jobCompletionIndex;
    }

    /**
     * @return the region name this task should convert
     * @throws IllegalStateException if neither mode is configured correctly
     */
    public String resolve() {
        String regionName = config.getRegionName();
        if (regionName != null && !regionName.isBlank()) {
            return regionName.strip();
        }

        String regionsFile = config.getRegionsFile();
        if (regionsFile == null || regionsFile.isBlank()) {
            throw new IllegalStateException(
                    "No region configured: set CONVERTER_REGION_NAME, or set CONVERTER_REGIONS_FILE "
                    + "when running as a Kubernetes Indexed Job");
        }
        return resolveFromRegionsFile();
    }

    /**
     * Pick the region for this Pod from {@code config.getRegionsFile()}.
     *
     * <p>Suggested steps:
     * <pre>
     * 1. Fail with a clear message if jobCompletionIndex is blank
     *    (the Job is probably missing "completionMode: Indexed").
     * 2. Parse jobCompletionIndex as an int.
     * 3. Read all lines of the regions file (Files.readAllLines).
     *    Ignore blank lines and lines starting with '#'; strip whitespace.
     * 4. If the index is out of range, fail with a message that shows the index
     *    and the number of regions (hint: "completions" in the Job must equal
     *    the number of regions).
     * 5. Return the region at that index.
     * </pre>
     *
     * Throw {@link IllegalStateException} for every failure: the Pod then exits
     * with code 1 and the error is visible in {@code kubectl logs}.
     */
    String resolveFromRegionsFile() {
        // Milestone 3 TODO: implement as described in the Javadoc above.
        throw new UnsupportedOperationException(
                "Milestone 3 TODO: implement RegionResolver.resolveFromRegionsFile()");
    }
}
