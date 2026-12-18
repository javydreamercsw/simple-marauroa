package com.reflexit.magiccards.core.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.Test;

/** Captures genuine H2 2.2.220 bytes with the current Jakarta/EclipseLink controllers. */
public class LegacyCardBinaryCaptureTest {
    private static final String MAIN_PU = "Card_Game_InterfacePU";

    @Test
    public void captureRealH22220CardDatabase() throws Exception {
        String requested = System.getProperty("legacyCardCaptureDirectory");
        assumeTrue("Opt-in capture requires -DlegacyCardCaptureDirectory=<new-empty-directory>", requested != null);
        Path capture = newEmptyDirectory(Path.of(requested));
        Path work = capture.resolve("work");
        Path database = work.resolve("card_manager.mv.db");
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                work, MAIN_PU, "drop-and-create-tables");
        try {
            CardDatabaseTestSupport.seedLegacyFixture(storage);
        } finally {
            storage.close();
        }
        assertTrue("The actual H2 capture file was not created", Files.size(database) > 0L);

        Properties manifest = new Properties();
        try (Connection connection = CardDatabaseTestSupport.connect(work)) {
            String driver = connection.getMetaData().getDriverVersion();
            String product = connection.getMetaData().getDatabaseProductVersion();
            assertTrue(driver, driver.startsWith("2.2.220"));
            assertTrue(product, product.startsWith("2.2.220"));
            manifest.setProperty("driver.metadata.version", driver);
            manifest.setProperty("product.metadata.version", product);
            manifest.setProperty("schema.signature",
                    String.join("\n", CardDatabaseTestSupport.completeSchemaSignature(connection)));
            manifest.setProperty("data.signature", dataSignature(
                    CardDatabaseTestSupport.dataSnapshot(connection)));
            Map<String, List<CardDatabaseTestSupport.ColumnSnapshot>> schema =
                    CardDatabaseTestSupport.schemaSnapshot(connection);
            assertEquals(CardDatabaseTestSupport.MAPPED_TABLES.size(), schema.size());
            for (String table : CardDatabaseTestSupport.MAPPED_TABLES) {
                assertFalse("Missing mapped schema " + table, schema.get(table).isEmpty());
            }
        }
        Path original = capture.resolve("card_manager.mv.db");
        Files.copy(database, original);
        String jar = Path.of(org.h2.Driver.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toString();
        manifest.setProperty("database.file", "card_manager.mv.db");
        manifest.setProperty("database.sha256", sha256(original));
        manifest.setProperty("database.bytes", Long.toString(Files.size(original)));
        manifest.setProperty("driver.groupId", "com.h2database");
        manifest.setProperty("driver.artifactId", "h2");
        manifest.setProperty("driver.version", "2.2.220");
        manifest.setProperty("driver.jar", jar);
        manifest.setProperty("driver.jar.sha256", sha256(Path.of(jar)));
        manifest.setProperty("capture.parent.revision", "656efdcaba68f888579dff22f9087b37c80120df");
        manifest.setProperty("java.version", System.getProperty("java.version"));
        manifest.setProperty("java.runtime", System.getProperty("java.runtime.name"));
        manifest.setProperty("persistence.provider", "EclipseLink 5.0.2 / Jakarta Persistence 3.2");
        manifest.setProperty("persistence.unit", MAIN_PU);
        manifest.setProperty("capture.command", "mvn --batch-mode -Dtest=LegacyCardBinaryCaptureTest -DlegacyCardCaptureDirectory=<new-empty-directory> -Dh2.version=2.2.220 test");
        manifest.setProperty("initialization", "CardDatabaseTestSupport.open/drop-and-create-tables/seedLegacyFixture/controllers");
        manifest.setProperty("fixture.card", "Legacy Card/LEGACY-EXT-1");
        manifest.setProperty("fixture.lob.hex", "0001027f80ff00");
        manifest.setProperty("fixture.amount", "3");
        try (OutputStream output = Files.newOutputStream(capture.resolve("capture.properties"))) {
            manifest.store(output, "Genuine H2 2.2.220 EclipseLink 5.0.2 controller-captured fixture");
        }
        assertEquals("The immutable original must equal the fully closed capture",
                Files.readAllBytes(database).length, Files.size(original));
        assertEquals(sha256(database), sha256(original));
    }

    static String dataSignature(Map<String, List<List<String>>> snapshot) {
        List<String> rows = new ArrayList<>();
        snapshot.forEach((table, values) -> values.forEach(row -> rows.add(table + "=" + row)));
        return String.join("\n", rows);
    }

    static String sha256(Path path) throws Exception {
        StringBuilder result = new StringBuilder();
        for (byte value : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))) {
            result.append(String.format("%02x", value & 0xff));
        }
        return result.toString();
    }

    private static Path newEmptyDirectory(Path path) throws Exception {
        assertTrue("Capture directory must be absolute: " + path, path.isAbsolute());
        if (Files.exists(path)) {
            assertTrue("Capture path is not a directory: " + path, Files.isDirectory(path));
            try (java.util.stream.Stream<Path> entries = Files.list(path)) {
                assertTrue("Capture directory must be new and empty: " + path, entries.findFirst().isEmpty());
            }
        } else {
            Files.createDirectories(path);
        }
        return path;
    }
}
