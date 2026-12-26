package com.bob.jr.utils;

public class LimitsHelper {

    public static final int MESSAGE_LIMIT = 2000;
    public static final int PLAYLIST_RETURN_LIMIT = 10;

    /**
     * Shortens a comma-separated list to fit the limit, cutting between entries.
     */
    public static String truncateList(final String list, final int limit) {
        if (list.length() <= limit) {
            return list;
        }
        final String suffix = ",...";
        final int lastComma = list.lastIndexOf(',', limit - suffix.length());
        return list.substring(0, lastComma > 0 ? lastComma : limit - suffix.length()) + suffix;
    }

    public static class SpeakingRateLimits {
        public static Double upperLimit = 4.0;
        public static Double lowerLimit = 0.25;
    }

    public static class PitchLimits {
        public static Double upperLimit = 20.0;
        public static Double lowerLimit = -20.0;
    }

}
