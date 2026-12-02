package hauraddon.gui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.jspecify.annotations.Nullable;

/**
 * One GUI render element holding a whole run of the native core's rectangles
 * (fills, gradients, anti-aliasing fringe pixels).
 *
 * Minecraft's GuiRenderState places every element by scanning the elements
 * already added for overlaps, so submitting thousands of single rects per frame
 * costs O(n^2) and fragments into thousands of layers. Batching a run between
 * text/clip commands into one element keeps the element count to ~100.
 *
 * quads: x0, y0, x1, y1, colTop, colBottom per rect, in physical pixels; the
 * pose maps physical pixels to GUI space.
 */
final class NativeBatch implements GuiElementRenderState {
    private final int[] quads;
    private final int count;
    private final Matrix3x2fc pose;
    private final @Nullable ScreenRectangle scissor;
    private final @Nullable ScreenRectangle bounds;

    NativeBatch(int[] quads, int count, Matrix3x2f pose, @Nullable ScreenRectangle scissor, ScreenRectangle rawBounds) {
        this.quads = quads;
        this.count = count;
        this.pose = pose;
        this.scissor = scissor;
        ScreenRectangle b = rawBounds.transformMaxBounds(pose);
        this.bounds = scissor != null ? scissor.intersection(b) : b;
    }

    boolean visible() { return bounds != null && count > 0; }

    @Override
    public void buildVertices(VertexConsumer v) {
        int[] q = quads;
        for (int i = 0, o = 0; i < count; i++, o += 6) {
            float x0 = q[o], y0 = q[o + 1], x1 = q[o + 2], y1 = q[o + 3];
            int ct = q[o + 4], cb = q[o + 5];
            v.addVertexWith2DPose(pose, x0, y0).setColor(ct);
            v.addVertexWith2DPose(pose, x0, y1).setColor(cb);
            v.addVertexWith2DPose(pose, x1, y1).setColor(cb);
            v.addVertexWith2DPose(pose, x1, y0).setColor(ct);
        }
    }

    @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    @Override public @Nullable ScreenRectangle scissorArea() { return scissor; }
    @Override public @Nullable ScreenRectangle bounds() { return bounds; }
}
