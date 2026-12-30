package de.erethon.hephaestus.utils;

/**
 * The connection was lost after a change was sent to the database, so it may or may not be stored. Whoever gives
 * items or money back after this could double them.
 */
public final class UnknownOutcomeException extends RuntimeException {

    public UnknownOutcomeException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Futures pack the errors of earlier steps into others. */
    public static boolean is(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownOutcomeException) {
                return true;
            }
        }
        return false;
    }
}
