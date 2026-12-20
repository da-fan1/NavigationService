package com.navigation.service.storage.lmdb;

import com.navigation.proto.GeoPoint;
import com.navigation.proto.NavigationEdge;
import com.navigation.proto.NavigationGraph;
import com.navigation.proto.NavigationNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LmdbGraphStoreTest {

    @TempDir
    Path tmp;

    private LmdbGraphStore open() {
        LmdbConfig config = new LmdbConfig();
        config.setPath(tmp.toString());
        config.setMapSizeBytes(64L * 1024 * 1024);
        return new LmdbGraphStore(config);
    }

    private static NavigationGraph graph(String region, int edges) {
        NavigationGraph.Builder b = NavigationGraph.newBuilder().setRegionName(region)
                .addNodes(NavigationNode.newBuilder().setId(1)
                        .setPosition(GeoPoint.newBuilder().setLatitude(40.7).setLongitude(-74.0)))
                .addNodes(NavigationNode.newBuilder().setId(2)
                        .setPosition(GeoPoint.newBuilder().setLatitude(40.8).setLongitude(-74.1)));
        for (int i = 0; i < edges; i++) {
            b.addEdges(NavigationEdge.newBuilder().setId(i).setFromNodeId(1).setToNodeId(2)
                    .setDistanceMeters(100 + i));
        }
        return b.build();
    }

    @Test
    void saveLoadExistsListDelete() {
        LmdbGraphStore store = open();
        try {
            NavigationGraph g = graph("manhattan", 3);

            assertThat(store.exists("manhattan")).isFalse();
            assertThat(store.load("manhattan")).isEmpty();

            store.save("manhattan", g);
            store.save("brooklyn", graph("brooklyn", 1));

            assertThat(store.exists("manhattan")).isTrue();
            assertThat(store.load("manhattan")).contains(g);
            assertThat(store.listRegions()).containsExactlyInAnyOrder("manhattan", "brooklyn");

            // overwrite
            NavigationGraph g2 = graph("manhattan", 5);
            store.save("manhattan", g2);
            assertThat(store.load("manhattan")).contains(g2);

            store.delete("manhattan");
            assertThat(store.exists("manhattan")).isFalse();
            assertThat(store.listRegions()).containsExactly("brooklyn");
        } finally {
            store.close();
        }
    }

    @Test
    void dataSurvivesReopen() {
        NavigationGraph g = graph("queens", 2);
        LmdbGraphStore first = open();
        first.save("queens", g);
        first.close();

        LmdbGraphStore second = open();
        try {
            assertThat(second.load("queens")).contains(g);
        } finally {
            second.close();
        }
    }
}
