package hauraddon.mixin.client;

import hauraddon.proxy.ProxyConfig;
import hauraddon.proxy.ProxyHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import net.minecraft.network.BandwidthDebugMonitor;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * This is the "MixinConnection" referenced in ProxyHandler's javadoc — it
 * actually routes the game's outgoing connection through the configured
 * proxy. ProxyHandler only builds the Netty proxy handler; without this
 * wired in, nothing about the real connection changes.
 *
 * TARGET (confirmed directly against this build's decompiled
 * net.minecraft.network.Connection):
 *
 *   public static void configureSerialization(
 *       ChannelPipeline pipeline, PacketFlow inboundDirection,
 *       boolean local, @Nullable BandwidthDebugMonitor monitor)
 *
 * This is the static helper Connection.connect(...) calls (via its
 * anonymous ChannelInitializer) right after adding the "timeout" handler,
 * and it's what builds the rest of the real packet pipeline (splitter,
 * flow-control, decoder, prepender, encoder). It's called with
 * inboundDirection = CLIENTBOUND and local = false for every real outbound
 * server connection — and also with local = true for the in-memory
 * singleplayer pipeline (configureInMemoryPipeline), which we must skip.
 *
 * We inject at RETURN and pipeline.addFirst(...) the proxy handshake
 * handler so it sits closest to the pipeline head — meaning, in Netty's
 * outbound event order, it's the last handler to see the connect() call
 * before it reaches the actual socket, letting it transparently swap in
 * the proxy's address and perform the SOCKS/HTTP handshake. This matches
 * the existing contract documented in ProxyHandler.createNettyProxyHandler().
 */
@Mixin(Connection.class)
public abstract class MixinConnection {

    @Inject(method = "configureSerialization", at = @At("RETURN"))
    private static void haruaddon$installProxyHandler(
            ChannelPipeline pipeline,
            PacketFlow inboundDirection,
            boolean local,
            @Nullable BandwidthDebugMonitor monitor,
            CallbackInfo ci
    ) {
        // Only the real outbound client connection needs the proxy — skip
        // local/in-memory (singleplayer) pipelines and the serverbound
        // direction (used on the server side, irrelevant to this client mod).
        if (local || inboundDirection != PacketFlow.CLIENTBOUND) return;

        ProxyConfig cfg = ProxyConfig.get();
        if (!cfg.isActive()) return;

        ChannelHandler proxyHandler = ProxyHandler.createNettyProxyHandler();
        if (proxyHandler != null) {
            pipeline.addFirst(proxyHandler);
        }
    }
}