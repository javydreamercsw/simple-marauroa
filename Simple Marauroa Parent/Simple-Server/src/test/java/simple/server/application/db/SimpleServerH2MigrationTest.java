package simple.server.application.db;

import static org.junit.Assert.assertEquals;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import marauroa.common.Log4J;
import marauroa.common.game.IRPZone;
import marauroa.common.game.RPObject;
import marauroa.server.db.DBTransaction;
import marauroa.server.db.TransactionPool;
import marauroa.server.game.db.DAORegister;
import marauroa.server.game.db.GameEventDAO;
import marauroa.server.game.db.RPZoneDAO;
import marauroa.server.game.rp.MarauroaRPZone;

/**
 * End-to-end migration test: exports the genuine H2 2.2.220 Simple Server
 * fixture using the old driver, imports it with H2 2.5.252, then verifies
 * that all zone data and game events are faithfully preserved.
 *
 * <p>Requires two system properties set by the {@code stage-h2-test-drivers}
 * Maven execution:
 * <ul>
 *   <li>{@code h2.driver.old} – path to {@code h2-2.2.220.jar}</li>
 *   <li>{@code h2.driver.new} – path to {@code h2-2.5.252.jar}</li>
 * </ul>
 *
 * <p>The original fixture at
 * {@code legacy-h2-2.2.220/simple_server.mv.db} is never modified.
 */
public class SimpleServerH2MigrationTest {

    private static final String OLD_VERSION = "2.2.220";
    private static final String NEW_VERSION = "2.5.252";
    private static final String JDBC_USER = "sa";
    /** Empty password for the Simple Server fixture (default DatabaseFactory credentials). */
    private static final String JDBC_PASSWORD = "";

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    /** Pool opened against the converted database; closed in {@link #tearDown()}. */
    private TransactionPool pool = null;

    /**
     * Ensure a minimal server.ini exists in the working directory so that
     * DAORegister.get() can initialise without reading a live server config.
     * Uses the same approach as AbstractSystemTest.checkINIFile().
     */
    private static boolean createdServerIni = false;

    @BeforeClass
    public static void ensureServerIni() throws IOException {
        File ini = new File("server.ini");
        if (!ini.exists()) {
            createdServerIni = true;
            ini.deleteOnExit();
            List<String> lines = Arrays.asList(
                    "factory_implementation=marauroa.server.game.rp.RPObjectFactory",
                    "jdbc_url=jdbc\\:h2\\:mem\\:test;DB_CLOSE_DELAY=-1",
                    "jdbc_class=org.h2.Driver",
                    "database_adapter=marauroa.server.db.adapter.H2DatabaseAdapter");
            Files.write(Paths.get(ini.getAbsolutePath()), lines, StandardCharsets.UTF_8);
        }
    }

    @org.junit.AfterClass
    public static void cleanUpAfterClass() {
        if (createdServerIni) {
            boolean deleted = new File("server.ini").delete();
            if (!deleted) {
                throw new AssertionError("cleanUpAfterClass: failed to delete owned server.ini — subsequent tests may read stale minimal config");
            }
        }
        // Reset Configuration singleton so subsequent tests re-read server.ini
        try {
            java.lang.reflect.Field confField =
                    marauroa.common.Configuration.class.getDeclaredField("configuration");
            confField.setAccessible(true);
            confField.set(null, null);
        } catch (Exception e) {
            throw new AssertionError("cleanUpAfterClass: failed to reset Configuration singleton — subsequent tests may NPE on system_password", e);
        }
        // Reset DAORegister so it re-registers with the fresh Configuration
        try {
            java.lang.reflect.Field daoField =
                    marauroa.server.game.db.DAORegister.class.getDeclaredField("instance");
            daoField.setAccessible(true);
            daoField.set(null, null);
        } catch (Exception e) {
            throw new AssertionError("cleanUpAfterClass: failed to reset DAORegister singleton — subsequent tests may NPE on system_password", e);
        }
    }

    @After
    public void tearDown() {
        if (pool != null) {
            pool.close();
            pool = null;
        }
        // Reset the global singleton so other tests can reinitialize with their own config
        resetGlobalTransactionPool();
    }

    private static void resetGlobalTransactionPool() {
        try {
            java.lang.reflect.Field field =
                    TransactionPool.class.getDeclaredField("dbtransactionPool");
            field.setAccessible(true);
            field.set(null, null);
        } catch (Exception ignored) {
            // Best-effort reset; not fatal if security manager blocks it
        }
    }

    @Test
    public void migratedSimpleServerPreservesRpZoneAndGameEvents() throws Exception {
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
        java.net.URL manifestUrl = SimpleServerH2MigrationTest.class.getResource(
                "/legacy-h2-2.2.220/capture.properties");
        assertNotNull("capture.properties must be on the test classpath", manifestUrl);
        Properties manifest = new Properties();
        try (InputStream input = manifestUrl.openStream()) {
            manifest.load(input);
        }
        assertEquals("Manifest must record H2 2.2.220", "2.2.220",
                manifest.getProperty("driver.version"));

        // --- Copy fixture to a fresh temp directory (never open the original) ---
        java.net.URL fixtureUrl = SimpleServerH2MigrationTest.class.getResource(
                "/legacy-h2-2.2.220/simple_server.mv.db");
        assertNotNull("simple_server.mv.db must be on the test classpath", fixtureUrl);
        Path inputDir = tmp.newFolder("input").toPath();
        Path sourceFile = inputDir.resolve("simple_server.mv.db");
        try (InputStream in = fixtureUrl.openStream()) {
            Files.copy(in, sourceFile, StandardCopyOption.REPLACE_EXISTING);
        }
        assertTrue("Fixture copy must be non-empty", Files.size(sourceFile) > 0L);
        String originalHash = sha256(sourceFile);
        assertEquals("Fixture hash must match the manifest baseline",
                manifest.getProperty("database.sha256"), originalHash);

        // --- Export: H2 2.2.220 driver in isolated child JVM ---
        Path exportDir = tmp.newFolder("export").toPath();
        Result exportResult = runMigration(oldH2Jar, JDBC_PASSWORD,
                "export",
                sourceFile.toString(),
                exportDir.toString(),
                OLD_VERSION,
                JDBC_USER);
        assertTrue("Export must succeed.\nstdout: " + exportResult.stdout
                + "\nstderr: " + exportResult.stderr,
                exportResult.exitCode == 0);
        assertTrue("script.sql must be produced by export",
                Files.isRegularFile(exportDir.resolve("script.sql")));
        assertTrue("script.sql must be non-empty",
                Files.size(exportDir.resolve("script.sql")) > 0L);

        // Source file must be unchanged after export
        assertEquals("Source fixture must be unchanged after export",
                originalHash, sha256(sourceFile));

        // --- Import: H2 2.5.252 driver in isolated child JVM ---
        Path convertedDir = tmp.newFolder("converted").toPath();
        Path targetFile = convertedDir.resolve("simple_server.mv.db");
        Result importResult = runMigration(newH2Jar, JDBC_PASSWORD,
                "import",
                exportDir.toString(),
                targetFile.toString(),
                NEW_VERSION,
                JDBC_USER);
        assertTrue("Import must succeed.\nstdout: " + importResult.stdout
                + "\nstderr: " + importResult.stderr,
                importResult.exitCode == 0);
        assertTrue("Converted file must exist", Files.isRegularFile(targetFile));
        assertTrue("Converted file must be non-empty", Files.size(targetFile) > 0L);

        // Source still unchanged after import
        assertEquals("Source fixture must be unchanged after import",
                originalHash, sha256(sourceFile));

        // --- Open converted database via TransactionPool (non-default DB URL) ---
        String dbBase = targetFile.toString().substring(0,
                targetFile.toString().length() - 6); // strip .mv.db
        Properties props = new Properties();
        props.setProperty("jdbc_class", "org.h2.Driver");
        props.setProperty("database_adapter",
                "marauroa.server.db.adapter.H2DatabaseAdapter");
        props.setProperty("jdbc_url", "jdbc:h2:file:" + dbBase);
        props.setProperty("jdbc_user", JDBC_USER);
        props.setProperty("jdbc_pwd", JDBC_PASSWORD);
        props.setProperty("count", "1");
        Log4J.init("marauroa/server/log4j.properties");
        pool = new TransactionPool(props);
        pool.registerGlobally();
        DAORegister.get(); // ensure DAOs registered (RPZoneDAO, GameEventDAO, etc.)

        RPZoneDAO zoneDAO = DAORegister.get().get(RPZoneDAO.class);
        GameEventDAO eventDAO = DAORegister.get().get(GameEventDAO.class);
        IRPZone.ID legacyZoneId = new IRPZone.ID("legacy-root-zone");

        // --- Verify: legacy-root-zone exists and matches captured bytes ---
        DBTransaction tx1 = pool.beginWork();
        try {
            assertTrue("Migrated rpzone must contain legacy-root-zone",
                    zoneDAO.hasRPZone(tx1, legacyZoneId));

            // Verify zone binary payload: size and protocol_version must match manifest
            Map<String, Object> zoneParams = new HashMap<>();
            zoneParams.put("zoneid", "legacy-root-zone");
            try (ResultSet result = tx1.query(
                    "SELECT data, protocol_version FROM rpzone WHERE zone_id='[zoneid]'",
                    zoneParams)) {
                assertTrue("Zone row must exist", result.next());
                byte[] data = result.getBytes("data");
                assertNotNull("Zone data must not be null", data);
                assertTrue("Zone data must be non-empty", data.length > 0);
                assertEquals("Migrated zone bytes must match captured size",
                        Integer.parseInt(manifest.getProperty("zone.bytes")), data.length);
                // sha256 of the decompressed zone bytes must match manifest
                assertEquals("Migrated zone binary payload sha256 must match captured value",
                        manifest.getProperty("zone.sha256"), sha256(data));
                Object pvObj = result.getObject("protocol_version");
                int actualPv = pvObj != null ? ((Number) pvObj).intValue() : 0;
                assertEquals("Migrated zone protocol_version must match captured value",
                        Integer.parseInt(manifest.getProperty("zone.protocolVersion")), actualPv);
            }

            // Verify zone deserialization: loadRPZone must populate objects correctly
            MarauroaRPZone loadedZone = new MarauroaRPZone("legacy-root-zone");
            zoneDAO.loadRPZone(tx1, loadedZone);
            assertTrue("Loaded zone must contain at least 1 object",
                    loadedZone.size() >= 1);
            boolean foundExpectedType = false;
            for (RPObject obj : loadedZone) {
                if ("legacy-root-object".equals(obj.get("type"))) {
                    foundExpectedType = true;
                    break;
                }
            }
            assertTrue("At least one object in legacy-root-zone must have type 'legacy-root-object' "
                    + "(from capture.properties fixture.rpobject.type)",
                    foundExpectedType);

            // Verify game event: source, type, parameter, and deterministic timestamp
            Map<String, Object> eventParams = new HashMap<>();
            eventParams.put("source", "legacy-root-player");
            try (ResultSet result = tx1.query(
                    "SELECT event, param1, timedate FROM gameevents WHERE source='[source]'",
                    eventParams)) {
                assertTrue("Game event row must exist for legacy-root-player",
                        result.next());
                assertEquals("Event type must match captured value",
                        "login", result.getString("event"));
                assertEquals("Event param1 must match captured value",
                        "legacy-event-parameter", result.getString("param1"));
                assertNotNull("Event timestamp must not be null",
                        result.getObject("timedate"));
                java.time.LocalDateTime storedLdt =
                        result.getObject("timedate", java.time.LocalDateTime.class);
                assertEquals("Event timestamp wall-clock must match fixture value (2001-09-08T20:46:40)",
                        java.time.LocalDateTime.of(2001, 9, 8, 20, 46, 40), storedLdt);
            }

            pool.commit(tx1);
        } catch (Exception e) {
            pool.rollback(tx1);
            throw e;
        }

        // --- Insert a new zone/object/event and verify ID allocation ---
        DBTransaction tx2 = pool.beginWork();
        try {
            // New zone with one RPObject; use MarauroaRPZone to avoid Lookup dependency
            MarauroaRPZone newZone = new MarauroaRPZone("migration-test-zone");
            RPObject newObj = new RPObject();
            newObj.store();
            newObj.put("type", "migration-test-object");
            newZone.assignRPObjectID(newObj);
            assertEquals("Zone-relative object ID must start at 1 for a new zone",
                    1, newObj.getInt("id"));
            assertEquals("Object zoneid must match new zone",
                    "migration-test-zone", newObj.get("zoneid"));

            zoneDAO.storeRPZone(tx2, newZone, Collections.singletonList(newObj));
            assertTrue("New zone must be persisted in this transaction",
                    zoneDAO.hasRPZone(tx2, new IRPZone.ID("migration-test-zone")));

            // Insert a second game event
            eventDAO.addGameEvent(tx2, "migration-test-player", "login",
                    "migration-test-param");

            pool.commit(tx2);
        } catch (Exception e) {
            pool.rollback(tx2);
            throw e;
        }

        // --- Close pool; verify persistence via direct JDBC (simulates reopen) ---
        pool.close();
        pool = null;
        try (Connection conn = java.sql.DriverManager.getConnection(
                "jdbc:h2:file:" + dbBase, JDBC_USER, JDBC_PASSWORD)) {
            // Two zones must be persisted: legacy-root-zone + migration-test-zone
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT count(*) FROM rpzone");
                    ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("Both rpzone rows must survive pool close/reopen",
                        2, rs.getInt(1));
            }
            // New zone row present
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT zone_id FROM rpzone WHERE zone_id='migration-test-zone'");
                    ResultSet rs = ps.executeQuery()) {
                assertTrue("migration-test-zone must be durable after reopen", rs.next());
            }
            // At least two game events (legacy + new)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT count(*) FROM gameevents");
                    ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue("Both game events must be durable after reopen",
                        rs.getInt(1) >= 2);
            }
        }

        // --- Final: original fixture must remain byte-for-byte unchanged ---
        assertEquals("Original fixture must never be modified throughout the migration test",
                originalHash, sha256(sourceFile));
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
     * JAR on the classpath so that old and new driver versions never conflict.
     * The JDBC password is passed via {@code H2_MIGRATION_PASSWORD} env var.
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
                continue; // skip: replaced by explicit h2Jar above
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

    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
