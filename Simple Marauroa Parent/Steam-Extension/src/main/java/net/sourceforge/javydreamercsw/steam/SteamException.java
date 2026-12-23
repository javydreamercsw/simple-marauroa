package net.sourceforge.javydreamercsw.steam;

public class SteamException extends Exception {

    public SteamException(String message) {
        super(message);
    }

    public SteamException(String message, Throwable cause) {
        super(message, cause);
    }
}
