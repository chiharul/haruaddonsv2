package hauraddon.module.thorn;

import hauraddon.util.RotationUtils;

/**
 * All step types available in a Thorn routine.
 * Each implements a single method: tick() which is called every client tick.
 *
 * tick() returns:
 *   StepResult.CONTINUE  — keep calling tick() next frame (step is ongoing)
 *   StepResult.DONE      — step finished, advance to the next one
 */
public class Steps {

    public enum StepResult { CONTINUE, DONE }

    // -----------------------------------------------------------------------
    // crouch()
    // Makes the player start sneaking immediately, then advances.
    // -----------------------------------------------------------------------
    public static class Crouch implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingSneak = true;
            ctx.mc.player.setShiftKeyDown(true);
            ctx.mc.options.keyShift.setDown(true);
            ctx.chat("§6[Thorn] §eCrouching.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // uncrouch()
    // Releases sneak.
    // -----------------------------------------------------------------------
    public static class Uncrouch implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingSneak = false;
            ctx.mc.player.setShiftKeyDown(false);
            ctx.mc.options.keyShift.setDown(false);
            ctx.chat("§6[Thorn] §eUncrouching.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // lookat(pitchRange, yawRange, speed)
    // Bezier-rotates the camera to a random angle within the given ranges.
    // pitchRange / yawRange are float[2] = { min, max }.
    // speed is client ticks for the animation (lower = faster).
    // -----------------------------------------------------------------------
    public static class LookAt implements Step {
        private final float[] pitchRange;
        private final float[] yawRange;
        private final int     speed;
        private boolean       started = false;
        private boolean       done    = false;

        public LookAt(float[] pitchRange, float[] yawRange, int speed) {
            this.pitchRange = pitchRange;
            this.yawRange   = yawRange;
            this.speed      = speed;
        }

        @Override
        public StepResult tick(StepContext ctx) {
            if (!started) {
                float pitch = ctx.randomFloat(pitchRange[0], pitchRange[1]);
                float yaw   = ctx.randomFloat(yawRange[0],   yawRange[1]);
                ctx.chat(String.format("§6[Thorn] §eRotating → pitch %.1f, yaw %.1f", pitch, yaw));
                RotationUtils.rotatePlayer(pitch, yaw, speed, () -> done = true);
                started = true;
            }
            return done ? StepResult.DONE : StepResult.CONTINUE;
        }

        @Override
        public void reset() { started = false; done = false; }
    }

    // -----------------------------------------------------------------------
    // swapto(itemName)
    // Swaps to the first hotbar slot whose custom name contains itemName.
    // -----------------------------------------------------------------------
    public static class SwapTo implements Step {
        private final String itemName;

        public SwapTo(String itemName) {
            this.itemName = itemName;
        }

        @Override
        public StepResult tick(StepContext ctx) {
            int slot = ctx.findHotbarSlot(itemName);
            if (slot != -1) {
                ((hauraddon.mixin.client.InventoryAccessor) ctx.mc.player.getInventory())
                        .setSelectedSlot(slot);
                ctx.chat("§6[Thorn] §eSwapped to §f" + itemName + " §e(slot " + (slot + 1) + ")");
            } else {
                ctx.chat("§6[Thorn] §cCouldn't find §f" + itemName + " §cin hotbar!");
            }
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // rightclick()
    // Sends one interactItem to the server (single click, not held).
    // -----------------------------------------------------------------------
    public static class RightClick implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.mc.gameMode.useItem(ctx.mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            ctx.chat("§6[Thorn] §eRight-clicked.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // holdclick()
    // Starts holding right-click. Every tick the RoutineRunner fires
    // interactItem so the server sees a continuous hold. Advances immediately;
    // the hold continues until releaseclick() is called or the world changes.
    // -----------------------------------------------------------------------
    public static class HoldClick implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingRightClick = true;
            ctx.mc.options.keyUse.setDown(true);
            ctx.mc.gameMode.useItem(ctx.mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            ctx.chat("§6[Thorn] §eHolding right-click.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
// drop()
// Simulates pressing the drop key (Q) to throw the held item.
// -----------------------------------------------------------------------
    public static class Drop implements Step {
        private final boolean fullStack;
        public Drop() { this(false); }
        public Drop(boolean fullStack) { this.fullStack = fullStack; }

        @Override
        public StepResult tick(StepContext ctx) {
            ctx.mc.options.keyDrop.setDown(true);
            ctx.mc.gameMode.dropItem(ctx.mc.player, fullStack);
            ctx.mc.options.keyDrop.setDown(false);
            ctx.chat("§6[Thorn] §eDropped " + (fullStack ? "stack" : "item") + ".");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // releaseclick()
    // Stops the right-click hold.
    // -----------------------------------------------------------------------
    public static class ReleaseClick implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingRightClick = false;
            ctx.mc.options.keyUse.setDown(false);
            ctx.chat("§6[Thorn] §eReleased right-click.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // leftclick()
    // Sends a single left-click attack.
    // -----------------------------------------------------------------------
    public static class LeftClick implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.mc.options.keyAttack.setDown(true);
            ctx.mc.gameMode.attack(ctx.mc.player,
                    ctx.mc.crosshairPickEntity != null ? ctx.mc.crosshairPickEntity
                            : ctx.mc.player); // fallback; normally used when targeting an entity
            ctx.mc.options.keyAttack.setDown(false);
            ctx.chat("§6[Thorn] §eLeft-clicked.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // holdleft()
    // Starts holding left-click (attack key) every tick until releaseleft().
    // -----------------------------------------------------------------------
    public static class HoldLeft implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingLeftClick = true;
            ctx.mc.options.keyAttack.setDown(true);
            ctx.chat("§6[Thorn] §eHolding left-click.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // releaseleft()
    // Stops the left-click hold.
    // -----------------------------------------------------------------------
    public static class ReleaseLeft implements Step {
        @Override
        public StepResult tick(StepContext ctx) {
            ctx.holdingLeftClick = false;
            ctx.mc.options.keyAttack.setDown(false);
            ctx.chat("§6[Thorn] §eReleased left-click.");
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // aftertickssince(ticks)
    // Waits until `ticks` server ticks have elapsed since the routine started.
    // Uses world.getTime() so it's server-side tick-accurate.
    // -----------------------------------------------------------------------
    public static class AfterTicksSince implements Step {
        private final long ticks;

        public AfterTicksSince(long ticks) {
            this.ticks = ticks;
        }

        @Override
        public StepResult tick(StepContext ctx) {
            long elapsed = ctx.mc.level.getGameTime() - ctx.routineStartTick;
            if (elapsed >= ticks) {
                ctx.chat("§6[Thorn] §e" + ticks + " ticks elapsed, continuing.");
                return StepResult.DONE;
            }
            return StepResult.CONTINUE;
        }
    }

    // -----------------------------------------------------------------------
    // wait(clientTicks)
    // Waits a fixed number of CLIENT ticks before advancing.
    // -----------------------------------------------------------------------
    public static class Wait implements Step {
        private final int ticks;
        private int elapsed = 0;

        public Wait(int ticks) { this.ticks = ticks; }

        @Override
        public StepResult tick(StepContext ctx) {
            elapsed++;
            if (elapsed >= ticks) {
                ctx.chat("§6[Thorn] §eWait of " + ticks + " ticks done.");
                return StepResult.DONE;
            }
            return StepResult.CONTINUE;
        }

        @Override
        public void reset() { elapsed = 0; }
    }

    // -----------------------------------------------------------------------
    // enablemodule(label, isEnabled, toggle)
    // Enables a module only if it isn't already on.
    // -----------------------------------------------------------------------
    public static class EnableModule implements Step {
        private final String              label;
        private final java.util.function.BooleanSupplier isEnabled;
        private final Runnable            toggle;

        public EnableModule(String label, java.util.function.BooleanSupplier isEnabled, Runnable toggle) {
            this.label     = label;
            this.isEnabled = isEnabled;
            this.toggle    = toggle;
        }

        @Override
        public StepResult tick(StepContext ctx) {
            if (!isEnabled.getAsBoolean()) {
                toggle.run();
                ctx.chat("§6[Thorn] §eEnabled §f" + label + "§e.");
            } else {
                ctx.chat("§6[Thorn] §7" + label + " already enabled, skipping.");
            }
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // disablemodule(label, isEnabled, toggle)
    // Disables a module only if it isn't already off.
    // -----------------------------------------------------------------------
    public static class DisableModule implements Step {
        private final String              label;
        private final java.util.function.BooleanSupplier isEnabled;
        private final Runnable            toggle;

        public DisableModule(String label, java.util.function.BooleanSupplier isEnabled, Runnable toggle) {
            this.label     = label;
            this.isEnabled = isEnabled;
            this.toggle    = toggle;
        }

        @Override
        public StepResult tick(StepContext ctx) {
            if (isEnabled.getAsBoolean()) {
                toggle.run();
                ctx.chat("§6[Thorn] §eDisabled §f" + label + "§e.");
            } else {
                ctx.chat("§6[Thorn] §7" + label + " already disabled, skipping.");
            }
            return StepResult.DONE;
        }
    }

    // -----------------------------------------------------------------------
    // clientchat(message)
    // Prints a message to the local chat only — NOT sent to the server.
    // -----------------------------------------------------------------------
    public static class ClientChat implements Step {
        private final String message;
        public ClientChat(String message) { this.message = message; }

        @Override
        public StepResult tick(StepContext ctx) {
            ctx.chat(message);
            return StepResult.DONE;
        }
    }


    // -----------------------------------------------------------------------
// lockinputs(clientTicks)
// Blocks all human input (WASD, mouse look, clicks, hotbar scroll)
// for the given number of client ticks.
// Thorn-driven steps are unaffected — they bypass the key binding path.
// -----------------------------------------------------------------------
    public static class LockInputs implements Step {
        private final int ticks;

        public LockInputs(int ticks) { this.ticks = ticks; }

        @Override
        public StepResult tick(StepContext ctx) {
            InputLock.INSTANCE.lock();

            net.minecraft.client.Minecraft mc = ctx.mc;

            // Snapshot whether Thorn is managing sneak (set by crouch() step)
            boolean thornIsSneaking = ctx.mc.player.isShiftKeyDown() && ctx.holdingSneak;

            mc.options.keyUp.setDown(false);
            mc.options.keyDown.setDown(false);
            mc.options.keyLeft.setDown(false);
            mc.options.keyRight.setDown(false);
            mc.options.keyJump.setDown(false);
            mc.options.keySprint.setDown(false);
            if (!thornIsSneaking) mc.options.keyShift.setDown(false);

            ctx.chat("§6[Thorn] §eInput locked for §f" + ticks + " §eticks.");

            final int[] elapsed = {0};
            ctx.addBackgroundTask(() -> {
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keyJump.setDown(false);
                mc.options.keySprint.setDown(false);
                // check live — Thorn may have crouched after the lock started
                if (!ctx.holdingSneak) mc.options.keyShift.setDown(false);

                elapsed[0]++;
                if (elapsed[0] >= ticks) {
                    InputLock.INSTANCE.unlock();
                    ctx.chat("§6[Thorn] §eInput unlocked.");
                    return false;
                }
                return true;
            });

            return StepResult.DONE;
        }

        @Override
        public void reset() {
            InputLock.INSTANCE.unlock(); // safety
        }
    }

    // -----------------------------------------------------------------------
    // serverchat(message)
    // Sends a message to the server as if the player typed it in chat.
    // Prefix with "/" to send a command instead of a chat message.
    // -----------------------------------------------------------------------
    public static class ServerChat implements Step {
        private final String message;
        public ServerChat(String message) { this.message = message; }

        @Override
        public StepResult tick(StepContext ctx) {
            if (ctx.mc.player == null) return StepResult.DONE;
            if (message.startsWith("/")) {
                ctx.mc.player.connection.sendCommand(message.substring(1));
            } else {
                ctx.mc.player.connection.sendChat(message);
            }
            ctx.chat("§6[Thorn] §7> §f" + message);
            return StepResult.DONE;
        }
    }
}