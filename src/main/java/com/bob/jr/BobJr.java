package com.bob.jr;

import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.channelevents.ChannelWatcher;
import com.bob.jr.commands.*;
import com.bob.jr.health.ConnectionHealth;
import com.bob.jr.health.HealthCheck;
import com.bob.jr.interfaces.ApplicationCommandInterface;
import com.bob.jr.interfaces.Command;
import com.bob.jr.utils.ServerResources;
import com.bob.jr.utils.UserFacingException;
import com.google.cloud.secretmanager.v1.AccessSecretVersionResponse;
import com.google.cloud.secretmanager.v1.SecretManagerServiceClient;
import com.google.cloud.secretmanager.v1.SecretVersionName;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManagers;
import com.sedmelluq.discord.lavaplayer.track.playback.NonAllocatingAudioFrameBuffer;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import discord4j.core.DiscordClientBuilder;
import discord4j.core.GatewayDiscordClient;
import discord4j.core.event.domain.VoiceStateUpdateEvent;
import discord4j.core.event.domain.interaction.ApplicationCommandInteractionEvent;
import discord4j.core.event.domain.message.MessageCreateEvent;
import discord4j.rest.util.AllowedMentions;
import io.grpc.LoadBalancerRegistry;
import io.grpc.NameResolverRegistry;
import io.grpc.internal.DnsNameResolverProvider;
import io.grpc.internal.PickFirstLoadBalancerProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import javax.annotation.Nullable;
import java.io.IOException;
import java.time.Duration;
import java.util.*;

public class BobJr {

    public static final String PROJECT_ID = "937970633558"; // load these from environment var
    public static final String TOKEN_SECRET_ID = "discord-api-key";
    public static final String TOKEN_SECRET_VERSION = "1";
    private static final Map<String, Command> commands = new HashMap<>();
    private static final Map<String, ApplicationCommandInterface> applicationCommands = new HashMap<>();
    private static final Logger logger = LoggerFactory.getLogger(BobJr.class);
    private static final int HEALTH_CHECK_PORT = 8080;
    private static final Duration DISCONNECT_GRACE = Duration.ofMinutes(2);
    // long enough that music survives being paused by a long announcement
    private static final Duration UNHEARD_TRACK_TIMEOUT = Duration.ofMinutes(10);
    private final ConnectionHealth health = new ConnectionHealth(this::isConnected, DISCONNECT_GRACE, System::nanoTime);
    // set once logged in
    private volatile GatewayDiscordClient client;

    // registering load balancing providers
    static {
        // Set these properties FIRST, before any other initialization
        System.setProperty("io.grpc.internal.USE_DNS_FOR_XDS", "true");
        System.setProperty("io.grpc.internal.DISABLE_XDS", "true");
        System.setProperty("GRPC_XDS_BOOTSTRAP", "");

        // Then register your load balancers
        LoadBalancerRegistry.getDefaultRegistry()
                .register(new PickFirstLoadBalancerProvider());

        NameResolverRegistry.getDefaultRegistry()
                .register(new DnsNameResolverProvider());
    }
    static {
        commands.put("ping", intent -> intent.messageCreateEvent().getMessage()
                .getChannel()
                .flatMap(channel -> channel.createMessage("Pong!"))
                .then());
    }

    public BobJr(@Nullable final String argToken) {
        setupHealthChecks();

        // resolve either env arg or program arg
        final var discordTokenEnv = System.getenv("DISCORD_TOKEN");
        final var token =  discordTokenEnv != null ? discordTokenEnv : argToken;

        // setup GCloud text to speech
        final TextToSpeech tts = setupTextToSpeech();

        // try to get secret
        final String secretToken = getSecretToken(token);

        // setup Discord client
        client = setupDiscordClient(token, secretToken);

        // setup commands
        final ServerResources serverResources = setupPlayerAndCommands(tts, client);

        // setup Channel Watcher
        final ChannelWatcher channelWatcher = new ChannelWatcher(serverResources);

        final var mentionCommands = new MentionCommands(client.getSelfId(), commands);
        client.getEventDispatcher().on(MessageCreateEvent.class)
                .flatMap(mentionCommands::handle)
                .subscribe();
        registerDiscordClientMemberListener(client, channelWatcher);

        // add heartbeats
        HeartBeats heartBeats = new HeartBeats(health);
        heartBeats.startAsync().awaitRunning();
    }

    /**
     * Waits for the Discord connection to end for good. Dropped connections that can be resumed don't count.
     */
    private void awaitDisconnect() {
        client.onDisconnect().block();
    }

    public static void main(final String[] args) {
        final Optional<String> optionalSecret = args.length > 0 ?
                Optional.ofNullable(args[0]) :
                Optional.ofNullable(System.getenv("BOB_JR_DISCORD_AUTH_KEY"));

        // other threads would keep the process running without a working bot, so exit and let the container restart
        try {
            new BobJr(optionalSecret.orElse(null)).awaitDisconnect();
            logger.error("Discord connection ended, exiting");
        } catch (final Throwable throwable) {
            logger.error("Bot failed, exiting", throwable);
        }
        System.exit(1);
    }

    private static void registerDiscordClientMemberListener(GatewayDiscordClient client, ChannelWatcher channelWatcher) {
        client.getEventDispatcher().on(VoiceStateUpdateEvent.class)
                .flatMap(channelWatcher::voiceStateUpdateEventHandler)
                .subscribe();
    }

    private static String getSecretToken(String token) {
        String secretToken = null;
        if (token == null) {
            try {
                final SecretManagerServiceClient secretClient = SecretManagerServiceClient.create();
                final AccessSecretVersionResponse response = secretClient.accessSecretVersion(SecretVersionName.newBuilder()
                        .setProject(PROJECT_ID)
                        .setSecret(TOKEN_SECRET_ID)
                        .setSecretVersion(TOKEN_SECRET_VERSION)
                        .build());
                secretToken = response.getPayload().getData().toStringUtf8();
            } catch (final IOException e) {
                e.printStackTrace();
            }
        }
        return secretToken;
    }

    private static GatewayDiscordClient setupDiscordClient(String token, String secretToken) {
        final String tokenProvided = secretToken == null ? token : secretToken;

        logger.info("client logging in...");
        final GatewayDiscordClient client = DiscordClientBuilder.create(tokenProvided)
                // replies can include track titles, which anyone can write
                .setDefaultAllowedMentions(AllowedMentions.suppressAll())
                .build()
                .gateway()
                .login()
                .block();
        logger.info("client logged in!");
        return client;
    }

    private void setupHealthChecks() {
        try {
            final var thread = new Thread(new HealthCheck(HEALTH_CHECK_PORT, health), "health-check");
            thread.setDaemon(true);
            thread.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private boolean isConnected() {
        return client != null && client.getGatewayClientGroup().find(0)
                .map(gateway -> gateway.isConnected()
                        .timeout(Duration.ofSeconds(1))
                        .onErrorReturn(false)
                        .blockOptional().orElse(false))
                .orElse(false);
    }

    private static TextToSpeech setupTextToSpeech() {
        TextToSpeech tts = null;
        try {
            tts = new TextToSpeech();
        } catch (final IOException ioe) {
            logger.error(ioe.getMessage());
        }
        return tts;
    }

    public static void logThrowableAndPrintStackTrace(final Throwable throwable) {
        logger.error(String.format("Error: %s", throwable.getMessage()));
        throwable.printStackTrace();
    }

    public Optional<ApplicationCommandInterface> getRegisteredCommandAction(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        return Optional.ofNullable(applicationCommands.get(applicationCommandInteractionEvent.getCommandName()));
    }

    private ServerResources setupPlayerAndCommands(final TextToSpeech tts, final GatewayDiscordClient client) {
        // setup audio player manager
        final AudioPlayerManager playerManager = setupAudioPlayerManager();

        final ServerResources serverResources = new ServerResources(client, playerManager, tts);

        // setup application commands
        final List<CommandRegistrar> commandRegistrars = List.of(
                setupBasicCommands(serverResources),
                setupPlayerCommands(serverResources),
                setupVoiceCommands(serverResources));

        // requesting the commands also fills in their handlers
        final var commandRequests = commandRegistrars.stream()
                .flatMap(commandRegistrar -> commandRegistrar.getApplicationCommandRequests().stream())
                .toList();
        commandRegistrars.forEach(commandRegistrar -> applicationCommands.putAll(commandRegistrar.getApplicationCommandInterfaces()));

        listenForApplicationCommands(client);
        new CommandStore(client).replaceCommands(commandRequests);

        return serverResources;
    }

    private void listenForApplicationCommands(GatewayDiscordClient client) {
        client.getEventDispatcher().on(ApplicationCommandInteractionEvent.class)
                // errors are handled per event; letting one escape would end the subscription for every slash command
                .flatMap(event -> Mono.defer(() -> getRegisteredCommandAction(event).orElseThrow().execute(event))
                        .onErrorResume(throwable -> replyWithError(event, throwable)))
                .subscribe();
    }

    private static Mono<Void> replyWithError(final ApplicationCommandInteractionEvent event, final Throwable throwable) {
        logger.error("Error handling application command '{}'", event.getCommandName(), throwable);
        final var message = UserFacingException.messageFor(throwable);
        return Mono.defer(() -> event.reply(message).withEphemeral(true).then())
                // a deferred command is already acknowledged, so its pending reply has to be edited instead
                .onErrorResume(alreadyAcknowledged -> event.editReply(message).then())
                .onErrorResume(replyError -> {
                    logger.warn("Could not send error reply for '{}': {}", event.getCommandName(), replyError.getMessage());
                    return Mono.empty();
                });
    }

    private static BasicCommands setupBasicCommands(ServerResources serverResources) {
        final BasicCommands basicCommands = new BasicCommands(serverResources);

        commands.put("ping", basicCommands::pingCommand);
        commands.put("join", basicCommands::joinCommand);
        commands.put("quit", basicCommands::leaveCommand);
        commands.put("leave", basicCommands::leaveCommand);
        commands.put("stop", basicCommands::stopCommand);

        return basicCommands;
    }

    private static PlayerCommands setupPlayerCommands(ServerResources serverResources) {
        final PlayerCommands playerCommands = new PlayerCommands(serverResources);

        commands.put("play", playerCommands::playCommand);
        commands.put("search", playerCommands::searchCommand);
        commands.put("playlist", playerCommands::playlistCommand);
        commands.put("volume", playerCommands::volumeCommand);
        commands.put("rickroll", playerCommands::rickRoll);
        commands.put("roll", playerCommands::roll);

        // test commands
        commands.put("play-announcement-track", playerCommands::playAnnouncementTrack);
        return playerCommands;
    }


    private static VoiceCommands setupVoiceCommands(ServerResources serverResources) {
        final VoiceCommands voiceCommands = new VoiceCommands(serverResources);

        // get voices
        commands.put("voices", voiceCommands::voicesCommand);
        commands.put("myvoice-all", voiceCommands::myVoiceAll);
        commands.put("myvoice", voiceCommands::myVoice);
        commands.put("pitch", voiceCommands::pitchCommand);
        commands.put("speaking-rate", voiceCommands::speakingRate);

        // answer to "Hey Bob"
        commands.put("listen", voiceCommands::listenCommand);
        commands.put("stop-listen", voiceCommands::stopListenCommand);

        // tts
        commands.put("tts", voiceCommands::ttsCommand);
        return voiceCommands;
    }

    private static AudioPlayerManager setupAudioPlayerManager() {
        final AudioPlayerManager playerManager = new DefaultAudioPlayerManager();
        playerManager.setPlayerCleanupThreshold(UNHEARD_TRACK_TIMEOUT.toMillis());
        playerManager.getConfiguration().setFrameBufferFactory(NonAllocatingAudioFrameBuffer::new);

        // register youtube plugin
        final var youtubeSourceManager = new YoutubeAudioSourceManager();
        playerManager.registerSourceManager(youtubeSourceManager);

        // excluding the built-in youtube audio source manager as it is deprecated
        AudioSourceManagers.registerRemoteSources(playerManager, YoutubeAudioSourceManager.class);
        AudioSourceManagers.registerLocalSource(playerManager);
        return playerManager;
    }
}
