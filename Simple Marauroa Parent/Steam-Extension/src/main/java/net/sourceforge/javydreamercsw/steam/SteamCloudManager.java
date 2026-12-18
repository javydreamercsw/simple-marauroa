package net.sourceforge.javydreamercsw.steam;

import com.codedisaster.steamworks.SteamAPICall;
import com.codedisaster.steamworks.SteamPublishedFileID;
import com.codedisaster.steamworks.SteamRemoteStorage;
import com.codedisaster.steamworks.SteamRemoteStorageCallback;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUGCHandle;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public class SteamCloudManager implements SteamRemoteStorageCallback {

    private SteamRemoteStorage remoteStorage;
    private boolean initialized = false;

    void onSteamInit() {
        remoteStorage = new SteamRemoteStorage(this);
        initialized = true;
    }

    void onSteamShutdown() {
        remoteStorage = null;
        initialized = false;
    }

    public boolean isCloudAvailable() {
        if (!initialized || remoteStorage == null) {
            return false;
        }
        return remoteStorage.isCloudEnabledForApp()
                && remoteStorage.isCloudEnabledForAccount();
    }

    public void syncToCloud(Path localDbFile) throws SteamException, IOException {
        requireInitialized();
        byte[] data = Files.readAllBytes(localDbFile);
        ByteBuffer buffer = ByteBuffer.allocateDirect(data.length);
        buffer.put(data);
        buffer.rewind();
        String cloudName = getCloudFileName(localDbFile);
        try {
            if (!remoteStorage.fileWrite(cloudName, buffer)) {
                throw new SteamException("Steam Cloud fileWrite failed for: " + cloudName);
            }
        } catch (com.codedisaster.steamworks.SteamException e) {
            throw new SteamException("Steam Cloud write error", e);
        }
    }

    public void syncFromCloud(Path localDbFile) throws SteamException, IOException {
        requireInitialized();
        String cloudName = getCloudFileName(localDbFile);
        int size = remoteStorage.getFileSize(cloudName);
        if (size <= 0) {
            throw new SteamException("Steam Cloud file not found or empty: " + cloudName);
        }
        ByteBuffer buffer = ByteBuffer.allocateDirect(size);
        int read;
        try {
            read = remoteStorage.fileRead(cloudName, buffer);
        } catch (com.codedisaster.steamworks.SteamException e) {
            throw new SteamException("Steam Cloud read error", e);
        }
        if (read != size) {
            throw new SteamException("Steam Cloud fileRead returned " + read + ", expected " + size);
        }
        byte[] data = new byte[size];
        buffer.rewind();
        buffer.get(data);
        Files.write(localDbFile, data);
    }

    public String getCloudFileName(Path localDbFile) {
        return localDbFile.getFileName().toString();
    }

    private void requireInitialized() throws SteamException {
        if (!initialized) {
            throw new SteamException("SteamCloudManager is not initialized — call SteamExtension.init() first");
        }
    }

    // SteamRemoteStorageCallback no-ops — we only use sync file operations
    @Override public void onFileShareResult(SteamUGCHandle handle, String fileName, SteamResult result) {}
    @Override public void onDownloadUGCResult(SteamUGCHandle handle, SteamResult result) {}
    @Override public void onPublishFileResult(SteamPublishedFileID fileId, boolean userNeedsToAcceptWorkshopLegalAgreement, SteamResult result) {}
    @Override public void onUpdatePublishedFileResult(SteamPublishedFileID fileId, boolean userNeedsToAcceptWorkshopLegalAgreement, SteamResult result) {}
    @Override public void onPublishedFileSubscribed(SteamPublishedFileID fileId, int appID) {}
    @Override public void onPublishedFileUnsubscribed(SteamPublishedFileID fileId, int appID) {}
    @Override public void onPublishedFileDeleted(SteamPublishedFileID fileId, int appID) {}
    @Override public void onFileWriteAsyncComplete(SteamResult result) {}
    @Override public void onFileReadAsyncComplete(SteamAPICall fileReadAsync, SteamResult result, int offset, int read) {}
}
