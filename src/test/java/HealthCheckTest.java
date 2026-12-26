import com.bob.jr.health.ConnectionHealth;
import com.bob.jr.health.HealthCheck;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

public class HealthCheckTest {

    private static String probe(final int port) throws IOException {
        try (final var socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            socket.setSoTimeout(5000);
            return new String(socket.getInputStream().readAllBytes());
        }
    }

    @Test
    public void keepsAnsweringAfterProbesHangUp() throws IOException {
        final var healthy = new AtomicBoolean(true);
        final var healthCheck = new HealthCheck(0, healthy::get);
        final var thread = new Thread(healthCheck);
        thread.setDaemon(true);
        thread.start();

        for (int i = 0; i < 100; i++) {
            final var socket = new Socket(InetAddress.getLoopbackAddress(), healthCheck.port());
            socket.setSoLinger(true, 0); // reset the connection instead of closing it politely
            socket.close();
        }

        assertEquals("OK", probe(healthCheck.port()));
        healthy.set(false);
        assertEquals("UNHEALTHY", probe(healthCheck.port()));
    }

    @Test
    public void onlyLongDisconnectsAreUnhealthy() {
        final var connected = new AtomicBoolean(true);
        final var seconds = new AtomicLong();
        final var health = new ConnectionHealth(connected::get, Duration.ofSeconds(60), () -> seconds.get() * 1_000_000_000L);

        assertTrue(health.getAsBoolean());
        connected.set(false);
        seconds.set(59);
        assertTrue(health.getAsBoolean());
        // counted from when it was last connected, not from the first check that failed
        seconds.set(61);
        assertFalse(health.getAsBoolean());

        connected.set(true);
        assertTrue(health.getAsBoolean());
        connected.set(false);
        assertTrue(health.getAsBoolean());
    }
}
