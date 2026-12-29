package com.bob.jr.utils;

import com.bob.jr.Announcement;
import com.bob.jr.GuildPlayer;
import com.bob.jr.PlaybackFailure;
import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.TrackScheduler;
import com.bob.jr.listening.Speaker;
import com.bob.jr.listening.VoiceListener;
import com.bob.jr.listening.WakePhraseSpotter;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import discord4j.common.util.Snowflake;
import discord4j.core.GatewayDiscordClient;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.channel.AudioChannel;
import discord4j.core.object.entity.channel.VoiceChannel;
import discord4j.core.spec.AudioChannelJoinSpec;
import discord4j.voice.VoiceConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

/**
 * What commands and event handlers need to join channels and play audio in any server.
 */
public class ServerResources {

    private static final Logger logger = LoggerFactory.getLogger(ServerResources.class);
    private static final Duration JOIN_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration REJOIN_DELAY = Duration.ofSeconds(1);
    private static final Duration PLAYBACK_START_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration LOAD_TIMEOUT = Duration.ofSeconds(60);

    private final GatewayDiscordClient gatewayClient;
    private final AudioPlayerManager audioPlayerManager;
    private final TextToSpeech textToSpeech;
    private final ConcurrentHashMap<Snowflake, GuildPlayer> guildPlayers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Snowflake, VoiceListener> voiceListeners = new ConcurrentHashMap<>();
    private final WakePhraseSpotter wakePhraseSpotter = new WakePhraseSpotter(this::greet);

    /**
     * @param textToSpeech null if it couldn't be set up; the bot still plays music without it
     */
    public ServerResources(final GatewayDiscordClient gatewayClient, final AudioPlayerManager audioPlayerManager, final TextToSpeech textToSpeech) {
        this.gatewayClient = gatewayClient;
        this.audioPlayerManager = audioPlayerManager;
        this.textToSpeech = textToSpeech;
    }

    public GatewayDiscordClient gatewayClient() {
        return gatewayClient;
    }

    public TextToSpeech textToSpeech() {
        if (textToSpeech == null) {
            throw new UserFacingException("Text to speech isn't available right now.");
        }
        return textToSpeech;
    }

    public TrackScheduler scheduler(final Snowflake guildId) {
        return guildPlayer(guildId).scheduler();
    }

    private GuildPlayer guildPlayer(final Snowflake guildId) {
        return guildPlayers.computeIfAbsent(guildId, id -> new GuildPlayer(audioPlayerManager));
    }

    private VoiceListener voiceListener(final Snowflake guildId) {
        return voiceListeners.computeIfAbsent(guildId, id -> new VoiceListener(id, wakePhraseSpotter::accept));
    }

    public String handleFile(final String fileName) {
        final var resource = getClass().getClassLoader().getResource("soundFiles/" + fileName);
        return resource != null
                ? resource.getFile() // file found in classpath
                : "/opt/bob-jr/soundFiles/" + fileName;
    }

    /**
     * The voice channel the bot is connected to in a server, or empty if it isn't in one.
     */
    public Mono<Snowflake> connectedChannelId(final Snowflake guildId) {
        return gatewayClient.getVoiceConnectionRegistry().getVoiceConnection(guildId)
                .flatMap(VoiceConnection::getChannelId)
                .timeout(JOIN_TIMEOUT);
    }

    public Mono<Void> joinMemberChannel(final Member member) {
        return member.getVoiceState()
                .flatMap(VoiceState::getChannel)
                // stage channels need the bot to be invited to speak
                .ofType(VoiceChannel.class)
                .switchIfEmpty(Mono.error(() -> new UserFacingException("Join a voice channel first, then try again.")))
                .flatMap(this::joinVoiceChannel)
                .then();
    }

    @SuppressWarnings("deprecation") // see VoiceListener
    private Mono<VoiceConnection> joinVoiceChannel(final VoiceChannel voiceChannel) {
        final var listener = voiceListener(voiceChannel.getGuildId());
        final var joinSpec = AudioChannelJoinSpec.builder()
                .provider(guildPlayer(voiceChannel.getGuildId()).audioProvider())
                .receiver(listener)
                // Discord only sends us audio while we aren't deafened
                .selfDeaf(!listener.isListening())
                .build();
        // asking to join the current channel again waits for a state change that may never come
        return voiceChannel.getVoiceConnection()
                .switchIfEmpty(Mono.defer(() -> voiceChannel.join(joinSpec)))
                .filterWhen(VoiceConnection::isConnected)
                // just after being kicked, joining can return the old connection while it's being removed
                .switchIfEmpty(Mono.delay(REJOIN_DELAY)
                        .flatMap(ignored -> voiceChannel.join(joinSpec))
                        .filterWhen(VoiceConnection::isConnected))
                .switchIfEmpty(Mono.error(() -> new UserFacingException("Couldn't connect to the voice channel.")))
                .doOnNext(listener::follow)
                .timeout(JOIN_TIMEOUT)
                .onErrorMap(TimeoutException.class, timeout -> new UserFacingException("Couldn't connect to the voice channel.", timeout));
    }

    /**
     * Joins a member's channel and answers them when they say "Hey Bob", until they ask to stop or the bot is told to leave.
     */
    public Mono<Void> startListening(final Member member) {
        final var listener = voiceListener(member.getGuildId());
        return Mono.defer(() -> {
            // opting in first means that asking to stop while this is still joining works
            final boolean newlyOptedIn = listener.optIn(member.getId());
            return Mono.fromRunnable(() -> {
                        textToSpeech(); // there's no point listening if we can't answer
                        startWakePhraseSpotter();
                    })
                    .subscribeOn(Schedulers.boundedElastic())
                    .then(Mono.defer(() -> joinMemberChannel(member)))
                    .then(Mono.defer(() -> updateDeafened(member.getGuildId())))
                    .then(Mono.<Void>defer(() -> listener.isListeningTo(member.getId())
                            ? Mono.empty()
                            : Mono.error(new UserFacingException("I was told to stop listening before I'd started."))))
                    .onErrorResume(error -> {
                        // if they were already being listened to, that still works
                        if (newlyOptedIn) {
                            listener.optOut(member.getId());
                        }
                        return Mono.defer(() -> updateDeafened(member.getGuildId()))
                                .onErrorComplete()
                                .then(Mono.error(error));
                    });
        });
    }

    public Mono<Void> stopListening(final Member member) {
        voiceListener(member.getGuildId()).optOut(member.getId());
        return updateDeafened(member.getGuildId());
    }

    /**
     * Forgets everyone who asked to be listened to, so the bot doesn't come back listening.
     */
    public void stopListeningToEveryone(final Snowflake guildId) {
        voiceListener(guildId).optOutEveryone();
    }

    private void startWakePhraseSpotter() {
        try {
            wakePhraseSpotter.start();
        } catch (final RuntimeException | LinkageError e) {
            throw new UserFacingException("Listening isn't available right now.", e);
        }
    }

    /**
     * Deafens the bot whenever nobody wants it to listen, so everyone can see whether it is.
     */
    private Mono<Void> updateDeafened(final Snowflake guildId) {
        return connectedChannelId(guildId)
                .flatMap(gatewayClient::getChannelById)
                .ofType(AudioChannel.class)
                .flatMap(channel -> channel.sendConnectVoiceState(false, !voiceListener(guildId).isListening()));
    }

    private void greet(final Speaker speaker) {
        // they may have opted out while this was being worked out
        if (!voiceListener(speaker.guildId()).isListeningTo(speaker.userId())) {
            return;
        }
        logger.info("Heard the wake phrase in server {}", speaker.guildId().asString());
        // if the bot has left, the answer would be saved up for the next time it joins
        connectedChannelId(speaker.guildId())
                .flatMap(channelId -> gatewayClient.getMemberById(speaker.guildId(), speaker.userId()))
                .flatMap(member -> speak(member, "Hi"))
                .subscribe(null, error -> logger.error("Couldn't answer the wake phrase", error));
    }

    /**
     * Loads music and plays it in place of any current music.
     *
     * @return the title of the track that started
     */
    public Mono<String> playMusic(final Snowflake guildId, final String location) {
        final var scheduler = scheduler(guildId);
        return load(guildId, location)
                .flatMap(item -> {
                    final var failure = new PlaybackFailure();
                    final AudioTrack track;
                    if (item instanceof AudioPlaylist playlist) {
                        track = scheduler.play(playlist, failure);
                    } else {
                        track = (AudioTrack) item;
                        scheduler.play(track, failure);
                    }
                    return confirmPlaying(track, failure);
                });
    }

    /**
     * Some tracks load but then can't be played, so give them a moment to fail before reporting success.
     */
    private static Mono<String> confirmPlaying(final AudioTrack track, final PlaybackFailure failure) {
        final var title = track.getInfo().title;
        final Mono<String> failed = failure.asMono()
                .flatMap(reason -> Mono.error(new UserFacingException(String.format("Couldn't play %s: %s", title, reason.getMessage()), reason)));
        final Mono<String> started = Flux.interval(Duration.ofMillis(100))
                .filter(tick -> track.getPosition() > 0)
                .next()
                .thenReturn(title);
        // it may be waiting behind an announcement, so running out of time isn't a failure
        return Mono.firstWithSignal(failed, started, Mono.delay(PLAYBACK_START_TIMEOUT).thenReturn(title));
    }

    /**
     * Speaks text in a member's voice, pausing any music.
     */
    public Mono<Void> speak(final Member member, final String text) {
        return Mono.fromCallable(() -> textToSpeech().synthesizeText(member, text))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(file -> playAnnouncement(member.getGuildId(),
                        new Announcement(file.toString(), 0, 0, () -> deleteFile(file))));
    }

    /**
     * Plays a clip, pausing any music. Completes when the clip has been queued.
     */
    public Mono<Void> playAnnouncement(final Snowflake guildId, final Announcement announcement) {
        final var scheduler = scheduler(guildId);
        return load(scheduler, announcement.location())
                .cast(AudioTrack.class)
                // until the scheduler has it, cleaning up is up to us
                .doOnError(error -> announcement.onFinished().run())
                .doOnCancel(announcement.onFinished())
                .doOnNext(track -> scheduler.announce(track, announcement))
                .then();
    }

    /**
     * @param orderingKey items with the same key are loaded one at a time, in the order they were requested
     */
    private Mono<AudioItem> load(final Object orderingKey, final String location) {
        return Mono.<AudioItem>create(sink -> {
                    final var loading = audioPlayerManager.loadItemOrdered(orderingKey, location, new AudioLoadResultHandler() {
                        @Override
                        public void trackLoaded(final AudioTrack track) {
                            sink.success(track);
                        }

                        @Override
                        public void playlistLoaded(final AudioPlaylist playlist) {
                            if (playlist.getTracks().isEmpty()) {
                                noMatches();
                            } else {
                                sink.success(playlist);
                            }
                        }

                        @Override
                        public void noMatches() {
                            sink.error(new UserFacingException("Couldn't find anything to play for that."));
                        }

                        @Override
                        public void loadFailed(final FriendlyException exception) {
                            sink.error(new UserFacingException("Couldn't load that: " + exception.getMessage(), exception));
                        }
                    });
                    // don't interrupt: the loader thread goes straight on to the next request
                    if (loading != null) {
                        sink.onCancel(() -> loading.cancel(false));
                    }
                })
                .timeout(LOAD_TIMEOUT)
                .onErrorMap(TimeoutException.class, timeout -> new UserFacingException("Loading that took too long.", timeout));
    }

    private static void deleteFile(final Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (final IOException e) {
            logger.warn("Couldn't delete {}: {}", file, e.getMessage());
        }
    }
}
