package com.navigation.core.osm;

import com.navigation.proto.NavigationEdge;
import com.navigation.proto.NavigationGraph;
import com.navigation.proto.NavigationNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.FileInputStream;
import java.nio.file.Path;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end conversion test against the local OSM file.
 *
 * <p><b>How to run:</b>
 * <pre>{@code
 * # From repo root (after ./scripts/fetch-osm.sh lower-manhattan):
 * ./scripts/run-tests.sh --all
 *
 * # Another file:
 * ./mvnw -pl navigation-core test -Dtest=OsmConversionIntegrationTest \
 *     -Dosm.integration.test=true -Dosm.file=/abs/path/to/city.osm
 * }</pre>
 *
 * <p>The test is skipped unless the system property {@code osm.integration.test=true}
 * is set, so it never blocks CI.
 */
@Tag("integration")
@EnabledIfSystemProperty(named = "osm.integration.test", matches = "true")
class OsmConversionIntegrationTest {

    /** Relative paths are resolved from the navigation-core/ module directory. */
    private static final Path OSM_FILE =
            Path.of(System.getProperty("osm.file", "../data/lower-manhattan.osm"));

    @Test
    void convertManhattanMap_printsStats() throws Exception {
        System.out.println("=== OSM → NavigationGraph conversion test ===");
        System.out.println("Input file : " + OSM_FILE);
        System.out.println("File size  : " + OSM_FILE.toFile().length() / 1024 + " KB");
        System.out.println();

        // ── Parse ─────────────────────────────────────────────────────────────
        long t0 = System.currentTimeMillis();
        OsmXmlParser parser = new OsmXmlParser();
        List<OsmElement> elements;
        try (FileInputStream fis = new FileInputStream(OSM_FILE.toFile())) {
            elements = parser.parse(fis);
        }
        long parseMs = System.currentTimeMillis() - t0;

        long nodeCount     = elements.stream().filter(e -> e instanceof OsmElement.Node).count();
        long wayCount      = elements.stream().filter(e -> e instanceof OsmElement.Way).count();
        long relationCount = elements.stream().filter(e -> e instanceof OsmElement.Relation).count();

        System.out.printf("Parse time : %d ms%n", parseMs);
        System.out.printf("OSM nodes  : %,d%n", nodeCount);
        System.out.printf("OSM ways   : %,d%n", wayCount);
        System.out.printf("Relations  : %,d%n%n", relationCount);

        assertThat(nodeCount).isGreaterThan(0);
        assertThat(wayCount).isGreaterThan(0);

        // ── Build graph ───────────────────────────────────────────────────────
        long t1 = System.currentTimeMillis();
        OsmGraphBuilder graphBuilder = new OsmGraphBuilder();
        NavigationGraph graph = graphBuilder.build(elements, OSM_FILE.getFileName().toString());
        long buildMs = System.currentTimeMillis() - t1;

        // ── Print summary ─────────────────────────────────────────────────────
        List<NavigationNode> nodes = graph.getNodesList();
        List<NavigationEdge> edges = graph.getEdgesList();

        long junctions = nodes.stream().filter(NavigationNode::getJunction).count();

        DoubleSummaryStatistics distStats = edges.stream()
                .mapToDouble(NavigationEdge::getDistanceMeters)
                .summaryStatistics();

        long shapePoints = edges.stream().mapToLong(NavigationEdge::getShapeCount).sum();

        System.out.printf("Build time      : %d ms%n", buildMs);
        System.out.printf("Graph nodes     : %,d (junctions: %,d)%n", nodes.size(), junctions);
        System.out.printf("Graph edges     : %,d%n", edges.size());
        System.out.printf("Total shape pts : %,d%n", shapePoints);
        System.out.printf("Edge dist (m)   : min=%.1f  avg=%.1f  max=%.1f%n",
                distStats.getMin(), distStats.getAverage(), distStats.getMax());
        System.out.printf("Bounding box    : lat [%.5f, %.5f]  lon [%.5f, %.5f]%n",
                graph.getBoundingBox().getMinLat(), graph.getBoundingBox().getMaxLat(),
                graph.getBoundingBox().getMinLon(), graph.getBoundingBox().getMaxLon());
        System.out.printf("Serialised size : %,d bytes%n%n", graph.getSerializedSize());

        // ── Top-10 longest edges ──────────────────────────────────────────────
        System.out.println("Top-10 longest edges:");
        edges.stream()
                .sorted((a, b) -> Double.compare(b.getDistanceMeters(), a.getDistanceMeters()))
                .limit(10)
                .forEach(e -> System.out.printf("  [%d] %s → %d  %.1f m  (%s)%n",
                        e.getId(), e.getFromNodeId(), e.getToNodeId(),
                        e.getDistanceMeters(), e.getName()));

        // ── Road-type breakdown ───────────────────────────────────────────────
        System.out.println("\nEdges by road type:");
        edges.stream()
                .collect(Collectors.groupingBy(NavigationEdge::getRoadType, Collectors.counting()))
                .entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(entry -> System.out.printf("  %-30s %,d%n", entry.getKey(), entry.getValue()));

        // ── Basic sanity checks ───────────────────────────────────────────────
        assertThat(graph.getNodesCount()).isGreaterThan(100);
        assertThat(graph.getEdgesCount()).isGreaterThan(200);
        assertThat(distStats.getMin()).isGreaterThanOrEqualTo(0.0);
        assertThat(distStats.getMax()).isLessThan(50_000.0); // no edge > 50 km in Manhattan
        assertThat(graph.getBoundingBox().getMinLat()).isLessThan(graph.getBoundingBox().getMaxLat());
    }
}
