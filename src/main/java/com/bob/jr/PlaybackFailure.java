package com.bob.jr;

import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Attached to a track as user data to find out if it fails after loading, as blocked videos do.
 */
public class PlaybackFailure {

    private final Sinks.One<Throwable> failure = Sinks.one();

    void report(final Throwable throwable) {
        failure.tryEmitValue(throwable);
    }

    /**
     * Emits the reason if the track fails, and otherwise never completes.
     */
    public Mono<Throwable> asMono() {
        return failure.asMono();
    }
}
