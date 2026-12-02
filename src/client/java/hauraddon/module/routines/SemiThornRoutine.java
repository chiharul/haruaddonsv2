package hauraddon.module.routines;

import hauraddon.module.GhastRightClick;
import hauraddon.module.thorn.Step;

import java.util.ArrayList;
import java.util.List;

import static hauraddon.module.ThornModule.StepFactories.*;

/**
 * Semi-Thorn routine.
 * Identical to ThornRoutine for now — customise as needed.
 */
public class SemiThornRoutine implements Routine {

    @Override
    public String getName() { return "SemiThorn"; }

    @Override
    public List<Step> buildSteps() {
        List<Step> r = new ArrayList<>();


        r.add(aftertickssince(300));

        r.add(rightclick());

        r.add(aftertickssince(434));
        r.add(rightclick());



        r.add(pause(80));


        r.add(enablemodule("GhastRightClick", GhastRightClick::isEnabled, GhastRightClick::toggle));

        return r;
    }
}