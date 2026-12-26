package com.bob.jr.health;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Healthy while the Discord connection is up. Discord drops connections routinely and they come back within seconds,
 * so a disconnect only counts once it has lasted a while.
 * <p>
 * Only learns about the connection when asked, so ask regularly rather than relying on probes to do it.
 */
public class ConnectionHealth implements BooleanSupplier {

    private final BooleanSupplier connected;
    private final long graceNanos;
    private final LongSupplier nanoClock;
    private long lastConnected;

    public ConnectionHealth(final BooleanSupplier connected, final Duration grace, final LongSupplier nanoClock) {
        this.connected = connected;
        this.graceNanos = grace.toNanos();
        this.nanoClock = nanoClock;
        this.lastConnected = nanoClock.getAsLong();
    }

    @Override
    public synchronized boolean getAsBoolean() {
        if (connected.getAsBoolean()) {
            lastConnected = nanoClock.getAsLong();
        }
        return nanoClock.getAsLong() - lastConnected < graceNanos;
    }
}
