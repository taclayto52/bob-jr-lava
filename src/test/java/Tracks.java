import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManagers;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.playback.NonAllocatingAudioFrameBuffer;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Real players and silent audio files, so tests cover how Lavaplayer actually behaves.
 */
class Tracks {

    static AudioPlayerManager playerManager() {
        final var manager = new DefaultAudioPlayerManager();
        manager.getConfiguration().setFrameBufferFactory(NonAllocatingAudioFrameBuffer::new);
        AudioSourceManagers.registerLocalSource(manager);
        return manager;
    }

    static Path writeFile(final Path directory, final String name, final int lengthMs) throws IOException {
        final var file = directory.resolve(name);
        final var format = new AudioFormat(48000, 16, 2, true, false);
        final int frames = 48 * lengthMs;
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(new byte[frames * format.getFrameSize()]), format, frames),
                AudioFileFormat.Type.WAVE, file.toFile());
        return file;
    }

    static AudioTrack load(final AudioPlayerManager manager, final Path file) {
        return (AudioTrack) manager.loadItemSync(new AudioReference(file.toString(), null));
    }

    static String name(final AudioTrack track) {
        return Path.of(track.getIdentifier()).getFileName().toString();
    }
}
