package hauraddon.module.thorn;

/**
 * A single step in a Thorn routine.
 * tick() is called every client tick until it returns DONE.
 */
public interface Step {
    Steps.StepResult tick(StepContext ctx);

    /** Called when the routine is reset so stateful steps can clear themselves. */
    default void reset() {}
}