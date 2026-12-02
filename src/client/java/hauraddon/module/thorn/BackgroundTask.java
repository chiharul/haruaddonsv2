package hauraddon.module.thorn;

/** A task that runs in parallel with the main step sequence. */
public interface BackgroundTask {
    /** Called every tick. Return true to keep running, false to remove. */
    boolean tick();
}