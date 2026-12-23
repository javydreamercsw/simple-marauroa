package simple.server.application.db;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import org.junit.Test;

import marauroa.common.Configuration;
import marauroa.common.Log4J;
import marauroa.common.game.RPObject;
import marauroa.server.db.DBTransaction;
import marauroa.server.db.TransactionPool;
import marauroa.server.game.db.DAORegister;
import marauroa.server.game.db.DatabaseFactory;
import marauroa.server.game.db.GameEventDAO;
import marauroa.server.game.db.RPZoneDAO;
import simple.server.core.engine.SimpleRPZone;

/**
 * Opt-in capture test for the genuine Simple Server H2 2.2.220 binary.
 * Run with: mvn --batch-mode -Dtest=SimpleServerLegacyCaptureTest
 *   -DlegacySimpleServerCaptureDirectory=&lt;new-empty-directory&gt; test
 *
 * This test is NOT part of the standard CI suite. It requires the explicit
 * system property to be set. The resulting fixture is uncommitted until Task 7.
 */
public class SimpleServerLegacyCaptureTest {

    /** Deterministic meaningful timestamp (2001-09-09T01:46:40 UTC). */
    private static final Timestamp FIXTURE_TIMESTAMP = new Timestamp(1_000_000_000_000L);

    @Test
    public void captureRealH22220SimpleServerDatabase() throws Exception {
        String requested = System.getProperty("legacySimpleServerCaptureDirectory");
        assumeTrue(
                "Opt-in capture requires -DlegacySimpleServerCaptureDirectory=<new-empty-directory>",
                requested != null);
        Path capture = newEmptyDirectory(Path.of(requested));
        Log4J.init("marauroa/server/log4j.properties");
        Path database = capture.resolve("work").resolve("simple_server.mv.db");
        Files.createDirectories(database.getParent());

        // Isolated configuration: file-backed H2, no server.ini, persistence disabled
        Configuration.setConfigurationFile(capture.resolve("synthetic-server.ini").toString());
        Configuration.setConfigurationPersitance(false);
        Configuration configuration = Configuration.getConfiguration();
        configuration.clear();
        configuration.set("database_adapter", "marauroa.server.db.adapter.H2DatabaseAdapter");
        configuration.set("jdbc_class", "org.h2.Driver");
        // H2 2.2.220 JDBC URL (no additional options needed for file-backed)
        String dbBase = database.toString().substring(0, database.toString().length() - 6);
        configuration.set("jdbc_url", "jdbc:h2:file:" + dbBase);
        configuration.set("jdbc_user", "sa");
        configuration.set("jdbc_pwd", "");
        configuration.set("count", "1");
        configuration.set("password_hash", "md5");
        configuration.set("account_creation_status", "active");
        configuration.set("character_creation_status", "active");

        // Use canonical DatabaseFactory path (same as Simple Server's production path)
        new DatabaseFactory().initializeDatabase();
        TransactionPool pool = TransactionPool.get();
        assertNotNull("DatabaseFactory must initialize its real global pool", pool);

        // Captured data
        String zoneId;
        int zoneObjectCount;
        byte[] zoneStoredBytes;
        int zoneProtocolVersion;
        int gameEventId;
        try {
            DBTransaction transaction = pool.beginWork();
            try {
                // Create a named zone with an identifiable storable RPObject
                SimpleRPZone zone = new SimpleRPZone("legacy-root-zone");
                zoneId = zone.getID().getID();
                RPObject rpObject = new RPObject();
                rpObject.store();
                rpObject.put("type", "legacy-root-object");
                rpObject.put("desc", "legacy-capture-fixture-2.2.220");
                rpObject.put("ts", Long.toString(FIXTURE_TIMESTAMP.getTime()));
                // Assign zone-relative ID without going through SimpleRPZone.add()
                // to avoid Lookup.getDefault() dependency in test environment
                zone.assignRPObjectID(rpObject);
                assertEquals("Zone-relative ID must be 1", 1, rpObject.getInt("id"));
                assertEquals("Zone ID must match", zoneId, rpObject.get("zoneid"));

                // Store the zone using the 3-arg overload for isolation
                DAORegister.get().get(RPZoneDAO.class).storeRPZone(
                        transaction, zone, Collections.singletonList(rpObject));

                // Verify the zone was stored
                assertTrue("RPZone must be in database",
                        DAORegister.get().get(RPZoneDAO.class).hasRPZone(transaction, zone.getID()));

                // Query the actual stored compressed bytes and protocol version
                Map<String, Object> zoneParams = new HashMap<>();
                zoneParams.put("zoneid", zoneId);
                try (ResultSet result = transaction.query(
                        "SELECT data, protocol_version FROM rpzone WHERE zone_id='[zoneid]'",
                        zoneParams)) {
                    assertTrue("Zone must have exactly one row", result.next());
                    zoneStoredBytes = result.getBytes("data");
                    Object pv = result.getObject("protocol_version");
                    zoneProtocolVersion = pv != null ? ((Number) pv).intValue() : 0;
                    assertTrue("Zone serialized bytes must be non-empty", zoneStoredBytes.length > 0);
                }
                zoneObjectCount = 1;

                // Add a game event with deterministic timestamp
                DAORegister.get().get(GameEventDAO.class).addGameEvent(
                        transaction,
                        FIXTURE_TIMESTAMP,
                        "legacy-root-player",
                        "login",
                        "legacy-event-parameter");

                // Query and assert the actual inserted game event row
                Map<String, Object> eventParams = new HashMap<>();
                eventParams.put("source", "legacy-root-player");
                try (ResultSet result = transaction.query(
                        "SELECT id, source, event, param1, timedate FROM gameevents"
                        + " WHERE source='[source]'", eventParams)) {
                    assertTrue("Game event row must exist", result.next());
                    gameEventId = result.getInt("id");
                    assertTrue("Game event must have positive id", gameEventId > 0);
                    assertEquals("Event type must match", "login", result.getString("event"));
                    assertEquals("Event source must match", "legacy-root-player",
                            result.getString("source"));
                    assertEquals("Event param1 must match", "legacy-event-parameter",
                            result.getString("param1"));
                    // Deterministic timestamp must be preserved
                    Timestamp storedTs = result.getTimestamp("timedate");
                    assertNotNull("Event timestamp must not be null", storedTs);
                    assertEquals("Event timestamp must match", FIXTURE_TIMESTAMP.getTime(),
                            storedTs.getTime());
                }

                pool.commit(transaction);
            } catch (Exception e) {
                pool.rollback(transaction);
                throw e;
            }
        } finally {
            pool.close();
        }

        // Verify the produced file and record driver/schema metadata via direct JDBC
        Path original = capture.resolve("simple_server.mv.db");
        Properties manifest = new Properties();
        String jdbcUrl = "jdbc:h2:file:" + dbBase;
        try (Connection connection = java.sql.DriverManager.getConnection(jdbcUrl, "sa", "")) {
            DatabaseMetaData metadata = connection.getMetaData();
            String driverVersion = metadata.getDriverVersion();
            String productVersion = metadata.getDatabaseProductVersion();
            assertTrue("Expected H2 2.2.220 driver, got: " + driverVersion,
                    driverVersion.startsWith("2.2.220"));
            assertTrue("Expected H2 2.2.220 product, got: " + productVersion,
                    productVersion.startsWith("2.2.220"));
            manifest.setProperty("driver.metadata.version", driverVersion);
            manifest.setProperty("product.metadata.version", productVersion);

            // Record schema signature: tables and columns
            List<String> schemaLines = new ArrayList<>();
            List<String> tables = new ArrayList<>();
            try (ResultSet result = metadata.getTables(null, "PUBLIC", null,
                    new String[]{"TABLE"})) {
                while (result.next()) {
                    tables.add(result.getString("TABLE_NAME").toUpperCase(Locale.ROOT));
                }
            }
            Collections.sort(tables);
            for (String table : tables) {
                try (ResultSet result = metadata.getColumns(null, "PUBLIC", table, null)) {
                    while (result.next()) {
                        schemaLines.add("COLUMN:" + table + ":" + result.getString("COLUMN_NAME")
                                + ":" + result.getInt("ORDINAL_POSITION")
                                + ":type=" + result.getInt("DATA_TYPE")
                                + ":size=" + result.getInt("COLUMN_SIZE")
                                + ":nullable=" + result.getInt("NULLABLE"));
                    }
                }
            }
            Collections.sort(schemaLines);
            manifest.setProperty("schema.signature", String.join("\n", schemaLines));

            // Record row counts as compact data signature
            List<String> dataCounts = new ArrayList<>();
            for (String table : tables) {
                try (PreparedStatement stmt = connection.prepareStatement(
                        "SELECT count(*) FROM \"" + table + "\"");
                        ResultSet result = stmt.executeQuery()) {
                    if (result.next()) {
                        dataCounts.add(table + "=" + result.getInt(1));
                    }
                }
            }
            manifest.setProperty("data.rowcounts", String.join(";", dataCounts));
        }
        Files.copy(database, original);
        String jar = Path.of(org.h2.Driver.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toString();
        manifest.setProperty("database.file", "simple_server.mv.db");
        manifest.setProperty("database.sha256", sha256(original));
        manifest.setProperty("database.bytes", Long.toString(Files.size(original)));
        manifest.setProperty("driver.groupId", "com.h2database");
        manifest.setProperty("driver.artifactId", "h2");
        manifest.setProperty("driver.version", "2.2.220");
        manifest.setProperty("driver.jar", jar);
        manifest.setProperty("driver.jar.sha256", sha256(Path.of(jar)));
        manifest.setProperty("java.version", System.getProperty("java.version"));
        manifest.setProperty("java.runtime", System.getProperty("java.runtime.name"));
        manifest.setProperty("persistence.type",
                "Marauroa DatabaseFactory / marauroa_init.sql");
        manifest.setProperty("capture.command",
                "mvn --batch-mode -Dtest=SimpleServerLegacyCaptureTest"
                + " -DlegacySimpleServerCaptureDirectory=<new-empty-directory> test");
        manifest.setProperty("initialization",
                "DatabaseFactory.initializeDatabase/JDBCSQLHelper/marauroa_init.sql"
                + "/UpdateScript.update");
        manifest.setProperty("zone.id", zoneId);
        manifest.setProperty("zone.object.count", Integer.toString(zoneObjectCount));
        manifest.setProperty("zone.bytes", Integer.toString(zoneStoredBytes.length));
        manifest.setProperty("zone.sha256", sha256(zoneStoredBytes));
        manifest.setProperty("zone.protocolVersion", Integer.toString(zoneProtocolVersion));
        manifest.setProperty("gameevent.id", Integer.toString(gameEventId));
        manifest.setProperty("fixture.zone", "legacy-root-zone");
        manifest.setProperty("fixture.rpobject.type", "legacy-root-object");
        manifest.setProperty("fixture.gameevent.source", "legacy-root-player");
        manifest.setProperty("fixture.gameevent.event", "login");
        manifest.setProperty("fixture.gameevent.param1", "legacy-event-parameter");
        manifest.setProperty("fixture.gameevent.timestamp",
                Long.toString(FIXTURE_TIMESTAMP.getTime()));
        try (OutputStream output = Files.newOutputStream(capture.resolve("capture.properties"))) {
            manifest.store(output,
                    "Genuine H2 2.2.220 Simple Server DatabaseFactory-captured fixture");
        }
        assertTrue("Zone bytes must be non-empty", zoneStoredBytes.length > 0);
        assertArrayEquals("Original file must remain unchanged by manifest generation",
                Files.readAllBytes(original), Files.readAllBytes(database));
    }

    private static Path newEmptyDirectory(Path path) throws Exception {
        assertTrue("Capture directory must be absolute: " + path, path.isAbsolute());
        if (Files.exists(path)) {
            assertTrue("Capture path is not a directory: " + path, Files.isDirectory(path));
            try (java.util.stream.Stream<Path> entries = Files.list(path)) {
                assertTrue("Capture directory must be new and empty: " + path,
                        entries.findFirst().isEmpty());
            }
        } else {
            Files.createDirectories(path);
        }
        return path;
    }

    static String sha256(Path path) throws Exception {
        return sha256(Files.readAllBytes(path));
    }

    static String sha256(byte[] bytes) throws Exception {
        StringBuilder result = new StringBuilder();
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            result.append(String.format("%02x", value & 0xff));
        }
        return result.toString();
    }
}
