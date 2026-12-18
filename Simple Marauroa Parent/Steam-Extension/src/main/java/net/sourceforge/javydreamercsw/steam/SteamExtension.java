package net.sourceforge.javydreamercsw.steam;

import com.codedisaster.steamworks.SteamAPI;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import marauroa.common.Configuration;
import simple.client.extension.SimpleClientExtension;

public class SteamExtension extends SimpleClientExtension {

    private static final long PUMP_INTERVAL_MS = 100;

    private final SteamCloudManager cloudManager = new SteamCloudManager();
    private final SteamAchievementManager achievementManager = new SteamAchievementManager();

    private volatile boolean running = false;
    private Thread pumpThread;

    /**
     * Initialises the Steam API. Reads steam_app_id from server.ini,
     * writes steam_appid.txt to the working directory (required by the
     * Steamworks SDK in dev mode), then calls SteamAPI.loadLibraries()
     * and SteamAPI.init().
     */
    public void init() throws SteamException {
        String appId;
        try {
            appId = Configuration.getConfiguration().get("steam_app_id");
        } catch (IOException e) {
            throw new SteamException("Could not read server.ini", e);
        }
        if (appId == null || appId.isBlank()) {
            throw new SteamException("steam_app_id is not set in server.ini");
        }

        writeSteamAppIdFile(appId);

        try {
            SteamAPI.loadLibraries();
        } catch (com.codedisaster.steamworks.SteamException e) {
            throw new SteamException("Failed to load Steamworks native libraries", e);
        }

        try {
            if (!SteamAPI.init()) {
                throw new SteamException("SteamAPI.init() failed — is Steam running?");
            }
        } catch (com.codedisaster.steamworks.SteamException e) {
            throw new SteamException("SteamAPI.init() threw an exception", e);
        }

        cloudManager.onSteamInit();
        achievementManager.onSteamInit();
        startPumpThread();
    }

    public void shutdown() {
        stopPumpThread();
        cloudManager.onSteamShutdown();
        achievementManager.onSteamShutdown();
        if (SteamAPI.isSteamRunning()) {
            SteamAPI.shutdown();
        }
    }

    public SteamCloudManager getCloudManager() {
        return cloudManager;
    }

    public SteamAchievementManager getAchievementManager() {
        return achievementManager;
    }

    private void writeSteamAppIdFile(String appId) throws SteamException {
        Path file = Paths.get("steam_appid.txt");
        try {
            Files.writeString(file, appId);
        } catch (IOException e) {
            throw new SteamException("Could not write steam_appid.txt", e);
        }
    }

    private void startPumpThread() {
        running = true;
        pumpThread = new Thread(() -> {
            while (running) {
                SteamAPI.runCallbacks();
                try {
                    Thread.sleep(PUMP_INTERVAL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }, "SteamCallbackPump");
        pumpThread.setDaemon(true);
        pumpThread.start();
    }

    private void stopPumpThread() {
        running = false;
        if (pumpThread != null) {
            pumpThread.interrupt();
            pumpThread = null;
        }
    }
}
