package com.navigation.service.storage.lmdb;

import com.google.protobuf.InvalidProtocolBufferException;
import com.navigation.proto.NavigationGraph;
import com.navigation.service.storage.GraphStore;
import jakarta.annotation.PreDestroy;
import org.lmdbjava.CursorIterable;
import org.lmdbjava.CursorIterable.KeyVal;
import org.lmdbjava.Dbi;
import org.lmdbjava.DbiFlags;
import org.lmdbjava.Env;
import org.lmdbjava.Txn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * LMDB-backed {@link GraphStore} using lmdbjava.
 *
 * <p><b>How it works (design intent):</b>
 * <ul>
 *   <li>One LMDB environment is opened at the configured {@code navigation.lmdb.path}.</li>
 *   <li>A single named database ({@code "graphs"}) maps
 *       {@code regionName (UTF-8 bytes)} → {@code NavigationGraph (protobuf bytes)}.</li>
 *   <li>All reads use LMDB's memory-mapped file, giving near-zero deserialization
 *       overhead on repeated loads.</li>
 *   <li>Writes are wrapped in a single write transaction for atomicity.</li>
 * </ul>
 *
 * <p><b>Implementation notes:</b>
 * <ul>
 *   <li>lmdbjava only accepts <em>direct</em> {@link ByteBuffer}s for keys and
 *       values – {@code ByteBuffer.wrap(byte[])} (heap) is rejected.</li>
 *   <li>lmdbjava reflects into {@code java.nio.Buffer}; on Java 17+ the JVM
 *       needs {@code --add-opens java.base/java.nio=ALL-UNNAMED} and
 *       {@code --add-opens java.base/sun.nio.ch=ALL-UNNAMED} (configured in
 *       this module's pom.xml for tests, {@code spring-boot:run} and the jar).</li>
 *   <li>{@link #load} parses the protobuf straight from the memory-mapped
 *       buffer inside the read transaction (no intermediate {@code byte[]}).</li>
 * </ul>
 *
 * <p><b>Dependencies:</b> {@code org.lmdbjava:lmdbjava} is already declared in
 * {@code pom.xml}.
 */
@Component
@Primary
public class LmdbGraphStore implements GraphStore {

    private static final Logger log = LoggerFactory.getLogger(LmdbGraphStore.class);
    private static final String DB_NAME = "graphs";

    private final LmdbConfig config;
    private Env<ByteBuffer> env;
    private Dbi<ByteBuffer> db;

    public LmdbGraphStore(LmdbConfig config) {
        this.config = config;
        openEnvironment();
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    private void openEnvironment() {
        Path dbPath = Path.of(config.getPath());
        try {
            Files.createDirectories(dbPath);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create LMDB directory " + dbPath, e);
        }
        env = Env.create()
                .setMapSize(config.getMapSizeBytes())
                .setMaxDbs(config.getMaxDbs())
                .open(dbPath.toFile());
        db = env.openDbi(DB_NAME, DbiFlags.MDB_CREATE);
        log.info("LMDB environment opened at {} (map size {} bytes)",
                dbPath.toAbsolutePath(), config.getMapSizeBytes());
    }

    @PreDestroy
    public void close() {
        if (db  != null) db.close();
        if (env != null) env.close();
        log.info("LmdbGraphStore closed");
    }

    // ── GraphStore ────────────────────────────────────────────────────────────

    @Override
    public void save(String regionName, NavigationGraph graph) {
        byte[] value = graph.toByteArray();
        ByteBuffer val = ByteBuffer.allocateDirect(value.length).put(value).flip();
        try (Txn<ByteBuffer> txn = env.txnWrite()) {
            db.put(txn, key(regionName), val);
            txn.commit();
        }
        log.debug("Saved graph '{}' to LMDB ({} bytes)", regionName, value.length);
    }

    @Override
    public Optional<NavigationGraph> load(String regionName) {
        try (Txn<ByteBuffer> txn = env.txnRead()) {
            ByteBuffer val = db.get(txn, key(regionName));
            if (val == null) return Optional.empty();
            // val points into the memory map and is only valid inside this txn,
            // so parse before the transaction closes.
            return Optional.of(NavigationGraph.parseFrom(val));
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException("Corrupt graph data for region: " + regionName, e);
        }
    }

    @Override
    public boolean exists(String regionName) {
        try (Txn<ByteBuffer> txn = env.txnRead()) {
            return db.get(txn, key(regionName)) != null;
        }
    }

    @Override
    public void delete(String regionName) {
        try (Txn<ByteBuffer> txn = env.txnWrite()) {
            db.delete(txn, key(regionName));
            txn.commit();
        }
    }

    @Override
    public Set<String> listRegions() {
        Set<String> regions = new LinkedHashSet<>();
        try (Txn<ByteBuffer> txn = env.txnRead();
             CursorIterable<ByteBuffer> it = db.iterate(txn)) {
            for (KeyVal<ByteBuffer> kv : it) {
                regions.add(StandardCharsets.UTF_8.decode(kv.key()).toString());
            }
        }
        return Collections.unmodifiableSet(regions);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** LMDB keys must be direct buffers (max 511 bytes by default). */
    private static ByteBuffer key(String regionName) {
        byte[] bytes = regionName.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocateDirect(bytes.length).put(bytes).flip();
    }
}
