package net.sourceforge.javydreamercsw.steam;

import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamLeaderboardEntriesHandle;
import com.codedisaster.steamworks.SteamLeaderboardHandle;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUserStats;
import com.codedisaster.steamworks.SteamUserStatsCallback;

public class SteamAchievementManager implements SteamUserStatsCallback {

    private SteamUserStats userStats;
    private boolean statsReceived = false;
    private boolean initialized = false;

    void onSteamInit() {
        userStats = new SteamUserStats(this);
        userStats.requestCurrentStats();
        initialized = true;
    }

    void onSteamShutdown() {
        userStats = null;
        statsReceived = false;
        initialized = false;
    }

    public void unlock(String achievementId) throws SteamException {
        requireStats();
        userStats.setAchievement(achievementId);
        userStats.storeStats();
    }

    public boolean isUnlocked(String achievementId) throws SteamException {
        requireStats();
        return userStats.isAchieved(achievementId, false);
    }

    public void clearAchievement(String achievementId) throws SteamException {
        requireStats();
        userStats.clearAchievement(achievementId);
        userStats.storeStats();
    }

    private void requireStats() throws SteamException {
        if (!initialized) {
            throw new SteamException("SteamAchievementManager is not initialized — call SteamExtension.init() first");
        }
        if (!statsReceived) {
            throw new SteamException("Steam user stats not yet received — wait for onUserStatsReceived callback");
        }
    }

    @Override
    public void onUserStatsReceived(long gameId, SteamID steamId, SteamResult result) {
        if (result == SteamResult.OK) {
            statsReceived = true;
        }
    }

    @Override public void onUserStatsStored(long gameId, SteamResult result) {}
    @Override public void onUserStatsUnloaded(SteamID steamId) { statsReceived = false; }
    @Override public void onUserAchievementStored(long gameId, boolean groupAchievement, String achievementName, int curProgress, int maxProgress) {}
    @Override public void onLeaderboardFindResult(SteamLeaderboardHandle leaderboard, boolean found) {}
    @Override public void onLeaderboardScoresDownloaded(SteamLeaderboardHandle leaderboard, SteamLeaderboardEntriesHandle entries, int entryCount) {}
    @Override public void onLeaderboardScoreUploaded(boolean success, SteamLeaderboardHandle leaderboard, int score, boolean scoreChanged, int globalRankNew, int globalRankPrevious) {}
    @Override public void onNumberOfCurrentPlayersReceived(boolean success, int players) {}
    @Override public void onGlobalStatsReceived(long gameId, SteamResult result) {}
}
