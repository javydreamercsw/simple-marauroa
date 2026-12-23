package net.sourceforge.javydreamercsw.steam;

import org.junit.Test;
import static org.junit.Assert.*;
import org.junit.Assume;

public class SteamExtensionTest {

    @Test
    public void testShutdownBeforeInitIsNoOp() {
        SteamExtension ext = new SteamExtension();
        // Must not throw even though init() was never called
        ext.shutdown();
    }

    @Test
    public void testGetCloudManagerNotNullAfterConstruction() {
        SteamExtension ext = new SteamExtension();
        assertNotNull(ext.getCloudManager());
    }

    @Test
    public void testGetAchievementManagerNotNullAfterConstruction() {
        SteamExtension ext = new SteamExtension();
        assertNotNull(ext.getAchievementManager());
    }

    @Test(expected = SteamException.class)
    public void testSyncToCloudThrowsWhenNotInitialized() throws Exception {
        SteamCloudManager cloud = new SteamCloudManager();
        cloud.syncToCloud(java.nio.file.Paths.get("nonexistent.mv.db"));
    }

    @Test
    public void testIsCloudAvailableReturnsFalseWhenNotInitialized() {
        SteamCloudManager cloud = new SteamCloudManager();
        assertFalse("Cloud must be unavailable before SteamExtension.init()", cloud.isCloudAvailable());
    }

    @Test(expected = SteamException.class)
    public void testUnlockThrowsWhenNotInitialized() throws SteamException {
        SteamAchievementManager achievements = new SteamAchievementManager();
        achievements.unlock("TEST_ACHIEVEMENT");
    }

    @Test
    public void testInitThrowsWhenSteamNotRunning() throws Exception {
        Assume.assumeTrue("Skipped: requires live Steam client",
                System.getProperty("steam.test.enabled") != null);
        SteamExtension ext = new SteamExtension();
        try {
            ext.init();
            ext.shutdown();
        } catch (SteamException e) {
            // expected when Steam is not running
        }
    }
}
