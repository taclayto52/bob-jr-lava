package com.bob.jr.health;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Healthy while the Discord connection is up. Discord drops connections routinely and they come back within seconds,
 * so a disconnect only counts once it has lasted a while.
 */
public class ConnectionHealth implements BooleanSupplier {

    private final BooleanSupplier connected;
    private final long graceNanos;
    private final LongSupplier nanoClock;
    private long disconnectedSince;
    private boolean wasConnected = true;

    public ConnectionHealth(final BooleanSupplier connected, final Duration grace, final LongSupplier nanoClock) {
        this.connected = connected;
        this.graceNanos = grace.toNanos();
        this.nanoClock = nanoClock;
    }

    @Override
    public synchronized boolean getAsBoolean() {
        final boolean isConnected = connected.getAsBoolean();
        if (wasConnected && !isConnected) {
            disconnectedSince = nanoClock.getAsLong();
        }
        wasConnected = isConnected;
        return isConnected || nanoClock.getAsLong() - disconnectedSince < graceNanos;
    }
}
