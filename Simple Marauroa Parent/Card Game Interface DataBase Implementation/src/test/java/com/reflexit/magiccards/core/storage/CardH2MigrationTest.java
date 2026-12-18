package com.reflexit.magiccards.core.storage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNotNull;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import jakarta.persistence.EntityManagerFactory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.reflexit.magiccards.core.storage.database.Card;
import com.reflexit.magiccards.core.storage.database.CardPK;
import com.reflexit.magiccards.core.storage.database.CardType;
import com.reflexit.magiccards.core.storage.database.controller.CardJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardTypeJpaController;

/**
 * End-to-end migration test: exports the genuine H2 2.2.220 card fixture with
 * the old driver, imports it into H2 2.5.252 via H2LegacyMigration CLI, then
 * verifies schema, data, and EclipseLink persistence compatibility.
 *
 * <p>Replaces {@code CardLegacyH2FileCompatibilityTest} (which opened the
 * 2.2.220 binary directly). This test validates the actual controlled
 * two-step migration path.
 *
 * <p>Requires two system properties set by the {@code stage-h2-test-drivers}
 * Maven execution:
 * <ul>
 *   <li>{@code h2.driver.old} – path to {@code h2-2.2.220.jar}</li>
 *   <li>{@code h2.driver.new} – path to {@code h2-2.5.252.jar}</li>
 * </ul>
 *
 * <p>The original fixture at
 * {@code legacy-card-database/h2-2.2.220/card_manager.mv.db} is never
 * modified.
 */
public class CardH2MigrationTest {

    private static final String MAIN_PU = "Card_Game_InterfacePU";
    private static final String OLD_VERSION = "2.2.220";
    private static final String NEW_VERSION = "2.5.252";
    /** Card fixture uses non-default credentials (root / card_manager). */
    private static final String JDBC_USER = CardDatabaseTestSupport.USER;
    private static final String JDBC_PASSWORD = CardDatabaseTestSupport.PASSWORD;
    /** LOB bytes seeded in the legacy fixture by LegacyCardBinaryCaptureTest. */
    private static final byte[] LEGACY_LOB = {0, 1, 2, 127, -128, -1, 0};

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void migratedCardDatabasePreservesSchemaDataAndAllowsExtension() throws Exception {
        String oldJarProp = System.getProperty("h2.driver.old");
        String newJarProp = System.getProperty("h2.driver.new");
        assumeNotNull(
                "h2.driver.old system property required (set by stage-h2-test-drivers Maven execution)",
                oldJarProp);
        assumeNotNull(
                "h2.driver.new system property required (set by stage-h2-test-drivers Maven execution)",
                newJarProp);
        Path oldH2Jar = Paths.get(oldJarProp);
        Path newH2Jar = Paths.get(newJarProp);
        assumeTrue("H2 2.2.220 JAR must exist: " + oldH2Jar, Files.isRegularFile(oldH2Jar));
        assumeTrue("H2 2.5.252 JAR must exist: " + newH2Jar, Files.isRegularFile(newH2Jar));

        // --- Load the genuine capture manifest ---
        Path manifestPath = CardDatabaseTestSupport.legacyCardManifest();
        assertTrue("Capture manifest must exist: " + manifestPath,
                Files.isRegularFile(manifestPath));
        Properties manifest = new Properties();
        try (InputStream input = Files.newInputStream(manifestPath)) {
            manifest.load(input);
        }
        assertEquals("Manifest must record H2 2.2.220", "2.2.220",
                manifest.getProperty("driver.version"));

        // --- Copy fixture to a fresh temp directory (never open original) ---
        Path inputDir = tmp.newFolder("input").toPath();
        Path sourceFile = CardDatabaseTestSupport.copyLegacyDatabase(inputDir);
        assertTrue("Fixture copy must be non-empty", Files.size(sourceFile) > 0L);
        String originalHash = sha256(sourceFile);
        assertEquals("Fixture hash must match the manifest baseline",
                manifest.getProperty("database.sha256"), originalHash);

        // --- Export: H2 2.2.220 driver (non-keywords flag for VALUE column) ---
        Path exportDir = tmp.newFolder("export").toPath();
        Result exportResult = runMigration(oldH2Jar, JDBC_PASSWORD,
                "export",
                sourceFile.toString(),
                exportDir.toString(),
                OLD_VERSION,
                JDBC_USER,
                "--allow-card-non-keywords");
        assertTrue("Export must succeed.\nstdout: " + exportResult.stdout
                + "\nstderr: " + exportResult.stderr,
                exportResult.exitCode == 0);
        assertTrue("script.sql must be produced by export",
                Files.isRegularFile(exportDir.resolve("script.sql")));
        assertTrue("script.sql must be non-empty",
                Files.size(exportDir.resolve("script.sql")) > 0L);

        // Source unchanged after export
        assertEquals("Source fixture must be unchanged after export",
                originalHash, sha256(sourceFile));

        // --- Import: H2 2.5.252 driver ---
        // Target must be named card_manager.mv.db so CardDatabaseTestSupport.open()
        // connects to the right file via its databaseUrl() helper.
        Path convertedDir = tmp.newFolder("converted").toPath();
        Path targetFile = convertedDir.resolve("card_manager.mv.db");
        Result importResult = runMigration(newH2Jar, JDBC_PASSWORD,
                "import",
                exportDir.toString(),
                targetFile.toString(),
                NEW_VERSION,
                JDBC_USER,
                "--allow-card-non-keywords");
        assertTrue("Import must succeed.\nstdout: " + importResult.stdout
                + "\nstderr: " + importResult.stderr,
                importResult.exitCode == 0);
        assertTrue("Converted file must exist", Files.isRegularFile(targetFile));
        assertTrue("Converted file must be non-empty", Files.size(targetFile) > 0L);

        // Source still unchanged after import
        assertEquals("Source fixture must be unchanged after import",
                originalHash, sha256(sourceFile));

        // --- Open converted database via CardDatabaseTestSupport (ddl=none) ---
        // "none" means EclipseLink uses the existing schema without regenerating it.
        DataBaseCardStorage<Object> storage =
                CardDatabaseTestSupport.open(convertedDir, MAIN_PU, "none");
        try {
            EntityManagerFactory emf = storage.getEntityManagerFactory();

            // --- Schema: MAPPED_TABLES must be preserved ---
            try (Connection conn = CardDatabaseTestSupport.connect(convertedDir)) {
                Map<String, List<CardDatabaseTestSupport.ColumnSnapshot>> schemaAfter =
                        CardDatabaseTestSupport.schemaSnapshot(conn);
                assertEquals("All mapped tables must be present after migration",
                        CardDatabaseTestSupport.MAPPED_TABLES.size(), schemaAfter.size());
                for (String table : CardDatabaseTestSupport.MAPPED_TABLES) {
                    List<CardDatabaseTestSupport.ColumnSnapshot> cols = schemaAfter.get(table);
                    assertNotNull("Table must exist after migration: " + table, cols);
                    assertFalse("Table must have columns after migration: " + table, cols.isEmpty());
                }
                // Compare full schema signature (columns + indexes) against captured baseline
                String expectedSchema = manifest.getProperty("schema.signature");
                assertNotNull("Captured schema.signature must be in manifest", expectedSchema);
                assertEquals("Migrated schema must match captured baseline (all MAPPED_TABLES)",
                        expectedSchema,
                        String.join("\n", CardDatabaseTestSupport.completeSchemaSignature(conn)));
            }

            // --- Data: find the legacy card and verify exact LOB bytes ---
            // The fixture was seeded with cardType id=1, card id=1
            CardType cardType = new CardTypeJpaController(emf).findCardType(1);
            assertNotNull("CardType id=1 must survive migration", cardType);
            assertEquals("CardType name must match fixture", "legacy-type", cardType.getName());

            CardPK legacyKey = new CardPK(cardType.getId());
            legacyKey.setId(1);
            Card legacyCard = new CardJpaController(emf).findCard(legacyKey);
            assertNotNull("Card id=1 must survive migration", legacyCard);
            assertEquals("Card name must match fixture", "Legacy Card", legacyCard.getName());
            assertEquals("Card external id must match fixture", "LEGACY-EXT-1", legacyCard.getId());
            assertArrayEquals("Card LOB bytes must exactly match the captured fixture value",
                    LEGACY_LOB, legacyCard.getText());

            // Generator: card_id rows must reflect the seeded fixture before extension
            int generatorBefore = generatorForTable(convertedDir, "card");
            assertEquals("Generator must be 1 (single seeded card) before extension",
                    1, generatorBefore);
            int cardTypeGeneratorBefore = generatorForTable(convertedDir, "card_type");
            assertEquals("card_type generator must be 1 (single seeded card_type) before extension",
                    1, cardTypeGeneratorBefore);

            assertEquals("Card count must be 1 before extension",
                    1, count(convertedDir, "SELECT count(*) FROM card"));

            // --- Append a second card and verify sequential ID allocation ---
            Card addedCard = new Card(new CardPK(cardType.getId()), "Migration Appended",
                    new byte[]{4, 5, 6});
            addedCard.setId("MIGRATION-EXT-2");
            addedCard.setCardType(cardType);
            new CardJpaController(emf).create(addedCard);

            assertTrue("Appended card must have a positive generated id",
                    addedCard.getCardPK().getId() > 0);
            assertEquals("Appended card id must be 2 (sequential after fixture id=1)",
                    2, addedCard.getCardPK().getId());
            assertFalse("Appended card PK must differ from legacy card PK",
                    legacyCard.getCardPK().equals(addedCard.getCardPK()));

            // card generator must have advanced from 1 to 2; card_type must be unchanged
            int generatorAfter = generatorForTable(convertedDir, "card");
            assertEquals("Generator must advance by 1 after a single card insert",
                    generatorBefore + 1, generatorAfter);
            assertEquals("card_type generator must be unchanged after card insert (no card_type inserted)",
                    cardTypeGeneratorBefore, generatorForTable(convertedDir, "card_type"));

            assertEquals("Card count must be 2 after extension",
                    2, count(convertedDir, "SELECT count(*) FROM card"));

            // --- Verify appended card is immediately readable from JPA ---
            Card reloaded = new CardJpaController(emf).findCard(
                    cardKey(addedCard.getCardPK().getId(), cardType.getId()));
            assertNotNull("Appended card must be immediately readable via JPA", reloaded);
            assertEquals("Appended card name must match", "Migration Appended", reloaded.getName());
            assertArrayEquals("Appended card bytes must match", new byte[]{4, 5, 6},
                    reloaded.getText());

            // Legacy card must still read its original LOB
            assertArrayEquals("Legacy card LOB must be unchanged after extension",
                    LEGACY_LOB,
                    new CardJpaController(emf).findCard(legacyKey).getText());

            // Schema must not have changed by the extension (ddl=none)
            try (Connection conn = CardDatabaseTestSupport.connect(convertedDir)) {
                String expectedSchema = manifest.getProperty("schema.signature");
                assertEquals("Schema must be unmodified by JPA extension with ddl=none",
                        expectedSchema,
                        String.join("\n", CardDatabaseTestSupport.completeSchemaSignature(conn)));
            }

        } finally {
            storage.close();
        }

        // --- Reopen to verify persisted writes survive EMF close ---
        DataBaseCardStorage<Object> storage2 =
                CardDatabaseTestSupport.open(convertedDir, MAIN_PU, "none");
        try {
            EntityManagerFactory emf2 = storage2.getEntityManagerFactory();
            CardType cardType2 = new CardTypeJpaController(emf2).findCardType(1);
            assertNotNull("CardType must still be present after reopen", cardType2);

            CardPK reopenKey = cardKey(2, cardType2.getId());
            Card persisted = new CardJpaController(emf2).findCard(reopenKey);
            assertNotNull("Appended card must persist after EMF close/reopen", persisted);
            assertEquals("Appended card name must persist", "Migration Appended",
                    persisted.getName());
            assertArrayEquals("Appended card bytes must persist", new byte[]{4, 5, 6},
                    persisted.getText());

            // Generator value must also survive reopen
            assertEquals("Generator must still be 2 after reopen",
                    2, generatorForTable(convertedDir, "card"));
            assertEquals("card_type generator must still be 1 after reopen",
                    1, generatorForTable(convertedDir, "card_type"));
        } finally {
            storage2.close();
        }

        // --- Final: original fixture must remain byte-for-byte unchanged ---
        assertEquals("Original fixture must never be modified throughout the migration test",
                originalHash, sha256(sourceFile));
    }

    // ---- Helper methods ----

    private static CardPK cardKey(int id, int typeId) {
        CardPK key = new CardPK(typeId);
        key.setId(id);
        return key;
    }

    private static int generatorForTable(Path directory, String tablename) throws Exception {
        try (Connection conn = CardDatabaseTestSupport.connect(directory);
                PreparedStatement ps = conn.prepareStatement(
                        "SELECT last_id FROM card_id WHERE tablename=?")) {
            ps.setString(1, tablename);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(tablename + " generator row must exist in card_id", rs.next());
                return ((Number) rs.getObject(1)).intValue();
            }
        }
    }

    private static int count(Path directory, String sql) throws Exception {
        try (Connection conn = CardDatabaseTestSupport.connect(directory);
                PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            assertTrue("count query must return a row", rs.next());
            return ((Number) rs.getObject(1)).intValue();
        }
    }

    // ---- ProcessBuilder helper (inlined from marauroa/tests H2MigrationProcess) ----

    private static final class Result {
        final int exitCode;
        final String stdout;
        final String stderr;

        Result(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    /**
     * Launches {@code H2LegacyMigration} in a child JVM with exactly one H2
     * JAR on the classpath. The JDBC password is passed via
     * {@code H2_MIGRATION_PASSWORD} env var.
     *
     * <p>When surefire's JUnit Platform provider is used, {@code java.class.path}
     * may not include all test dependencies.  This method adds the Marauroa JAR
     * (which contains {@code H2LegacyMigration}) explicitly by resolving its
     * code source location via the current class loader.
     */
    private static Result runMigration(Path h2Jar, String password,
            String... toolArgs) throws IOException, InterruptedException {
        String javaExe = Paths.get(System.getProperty("java.home"), "bin", "java").toString();

        // Locate the Marauroa JAR (contains H2LegacyMigration) from the current classloader
        String marauraoJarPath = null;
        try {
            java.security.ProtectionDomain pd =
                    Class.forName("marauroa.tools.h2.H2LegacyMigration").getProtectionDomain();
            if (pd != null && pd.getCodeSource() != null
                    && pd.getCodeSource().getLocation() != null) {
                marauraoJarPath = Paths.get(pd.getCodeSource().getLocation().toURI()).toString();
            }
        } catch (Exception ignored) {
            // Falls through; marauroa JAR should still be in java.class.path
        }

        // Build classpath: specific H2 JAR first; Marauroa JAR (if found); then rest
        // excluding other H2 JARs to prevent version conflicts
        String current = System.getProperty("java.class.path", "");
        String[] entries = current.isEmpty() ? new String[0]
                : current.split(File.pathSeparator);
        StringBuilder cp = new StringBuilder(h2Jar.toAbsolutePath().toString());
        if (marauraoJarPath != null) {
            cp.append(File.pathSeparatorChar).append(marauraoJarPath);
        }
        for (String entry : entries) {
            String name = Paths.get(entry).getFileName().toString().toLowerCase();
            if (name.startsWith("h2") && name.endsWith(".jar")) {
                continue; // replaced by explicit h2Jar
            }
            cp.append(File.pathSeparatorChar).append(entry);
        }

        java.util.List<String> command = new java.util.ArrayList<>();
        command.add(javaExe);
        command.add("-cp");
        command.add(cp.toString());
        command.add("marauroa.tools.h2.H2LegacyMigration");
        for (String arg : toolArgs) {
            command.add(arg);
        }

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.environment().put("H2_MIGRATION_PASSWORD", password != null ? password : "");

        Process process = pb.start();
        ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();
        Thread t1 = new Thread(() -> {
            try {
                process.getInputStream().transferTo(stdoutBuf);
            } catch (IOException ignored) {
            }
        });
        Thread t2 = new Thread(() -> {
            try {
                process.getErrorStream().transferTo(stderrBuf);
            } catch (IOException ignored) {
            }
        });
        t1.start();
        t2.start();

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("H2 migration child JVM timed out after 120 seconds");
        }
        boolean t1Done = false, t2Done = false;
        try { t1.join(5000); t1Done = !t1.isAlive(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        try { t2.join(5000); t2Done = !t2.isAlive(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (!t1Done) System.err.println("WARNING: stdout reader did not finish in 5s");
        if (!t2Done) System.err.println("WARNING: stderr reader did not finish in 5s");

        return new Result(
                process.exitValue(),
                stdoutBuf.toString(StandardCharsets.UTF_8),
                stderrBuf.toString(StandardCharsets.UTF_8));
    }

    private static String sha256(Path path) throws Exception {
        return sha256(Files.readAllBytes(path));
    }

    static String sha256(byte[] bytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
