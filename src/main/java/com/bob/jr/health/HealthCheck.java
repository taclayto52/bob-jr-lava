package com.bob.jr.health;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

/**
 * Sends "OK" to anything that connects while the bot is healthy, and "UNHEALTHY" otherwise.
 */
public class HealthCheck implements Runnable {

    private static final Logger logger = LoggerFactory.getLogger(HealthCheck.class);
    private final ServerSocket serverSocket;
    private final BooleanSupplier healthy;

    public HealthCheck(final int port, final BooleanSupplier healthy) throws IOException {
        this.serverSocket = new ServerSocket(port);
        this.healthy = healthy;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    @Override
    public void run() {
        while (!serverSocket.isClosed()) {
            // probes often hang up early, which must not stop later ones being answered
            try (final var socket = serverSocket.accept()) {
                socket.getOutputStream().write((healthy.getAsBoolean() ? "OK" : "UNHEALTHY").getBytes(StandardCharsets.US_ASCII));
            } catch (final IOException | RuntimeException e) {
                logger.debug("Health check connection failed: {}", e.getMessage());
            }
        }
    }
}
