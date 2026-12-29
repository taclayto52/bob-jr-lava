import com.bob.jr.listening.WakePhraseSpotter;
import io.grpc.LoadBalancerProvider;
import io.grpc.NameResolverProvider;
import moe.kyokobot.libdave.NativeDaveFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs against the shadow jar we ship, not the Gradle classpath, to catch things lost while packaging.
 */
public class PackagedJarTest {

    @Test
    public void grpcCanResolveDnsNames() {
        assertTrue(ServiceLoader.load(NameResolverProvider.class).stream()
                        .anyMatch(provider -> provider.type().getName().equals("io.grpc.internal.DnsNameResolverProvider")),
                "Google calls fail without gRPC's DNS resolver; check how shadowJar merges META-INF/services");
    }

    @Test
    public void grpcHasDefaultLoadBalancer() {
        assertTrue(ServiceLoader.load(LoadBalancerProvider.class).stream()
                .anyMatch(provider -> provider.type().getName().equals("io.grpc.internal.PickFirstLoadBalancerProvider")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "natives/darwin/libdave-jvm.dylib",
            "natives/linux-x86-64/libdave-jvm.so",
            "natives/linux-aarch64/libdave-jvm.so"
    })
    public void voiceEncryptionIsBundledForEveryPlatformWeRunOn(final String library) {
        assertNotNull(getClass().getClassLoader().getResource(library),
                "Discord closes voice connections with code 4017 without " + library);
    }

    @Test
    public void voiceEncryptionLoadsOnThisMachine() {
        assertDoesNotThrow(NativeDaveFactory::ensureAvailable);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "sherpa-onnx/native/osx-aarch64/libsherpa-onnx-jni.dylib",
            "sherpa-onnx/native/linux-x64/libsherpa-onnx-jni.so",
            "sherpa-onnx/native/linux-aarch64/libsherpa-onnx-jni.so"
    })
    public void wakePhraseLibraryIsBundledForEveryPlatformWeRunOn(final String library) {
        assertNotNull(getClass().getClassLoader().getResource(library), "/listen can't work without " + library);
    }

    @Test
    public void wakePhraseModelLoadsOnThisMachine() {
        assertDoesNotThrow(new WakePhraseSpotter(speaker -> {
        })::start);
    }
}
