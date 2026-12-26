package com.bob.jr.utils;

/**
 * A failure whose message is written for the person who ran the command, so it's safe to send as the reply.
 */
public class UserFacingException extends RuntimeException {

    public static final String GENERIC_MESSAGE = "Something went wrong running that command.";

    public UserFacingException(final String message) {
        super(message);
    }

    public UserFacingException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /**
     * What to tell the user about any failure.
     */
    public static String messageFor(final Throwable throwable) {
        return throwable instanceof UserFacingException ? throwable.getMessage() : GENERIC_MESSAGE;
    }
}
