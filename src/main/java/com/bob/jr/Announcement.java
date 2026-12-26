package com.bob.jr;

/**
 * A clip played over the music.
 *
 * @param startMs    where in the file to start
 * @param lengthMs   how much of it to play; 0 plays to the end
 * @param onFinished run once when the clip is done with, whether or not it played
 */
public record Announcement(String location, long startMs, long lengthMs, Runnable onFinished) {
}
