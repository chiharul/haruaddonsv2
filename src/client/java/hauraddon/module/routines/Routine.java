package hauraddon.module.routines;

import hauraddon.module.thorn.Step;

import java.util.List;

/**
 * A named, self-contained routine that can be selected in the click GUI.
 * Implement buildSteps() to define what the routine does.
 */
public interface Routine {
    /** Display name shown in the GUI dropdown. */
    String getName();

    /** Builds and returns the list of steps to execute. Called fresh each trigger. */
    List<Step> buildSteps();
}