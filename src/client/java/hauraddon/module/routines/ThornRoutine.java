package hauraddon.module.routines;

import hauraddon.module.GhastRightClick;
import hauraddon.module.thorn.Step;

import java.util.ArrayList;
import java.util.List;

import static hauraddon.module.ThornModule.StepFactories.*;

/**
 * Full Thorn routine.
 * Triggered when a "Thorn" bossbar is detected and this routine is enabled.
 */
public class ThornRoutine implements Routine {

    @Override
    public String getName() { return "Thorn"; }

    @Override
    public List<Step> buildSteps() {
        List<Step> r = new ArrayList<>();
        r.add(crouch());
        r.add(lockinputs(100));
        r.add(swapto("aspect of the void"));
        r.add(lookat(new float[]{ -15.1f, -14.5f }, new float[]{ 11.3f, 12.2f }, new int[]{7, 9}, true, new float[]{ 0.66f, 0.77f }));

        r.add(crouch());
        r.add(pause(10));
        r.add(rightclick());
        r.add(pause(10));
        r.add(lookat(new float[]{ -5f, 6f }, new float[]{ -99f, -84f }, 10, true));

        r.add(swapto("tribal spear"));

//r.add(pause(40));
        r.add(aftertickssince(200));

        r.add(drop());

        r.add(aftertickssince(300));

        r.add(rightclick());
        r.add(pause(10));

        r.add(swapto("aspect of the void"));
        r.add(pause(20));
        r.add(lookat( new float[]{ 7f, 7f }, new float[]{ -106f, -105f },new int[]{7, 9}, true, new float[]{ 0.4f, 0.5f }));
        r.add(pause(5));
        r.add(rightclick());
        r.add(pause(10));
        r.add(lookat( new float[]{ -8.5f, -6.2f }, new float[]{ 53.6f, 55.1f },new int[]{7, 9}, true, new float[]{ 0.66f, 0.77f }));

        r.add(pause(5));
        r.add(swapto("tribal spear"));
        r.add(aftertickssince(428));
//      r.add(aftertickssince(434));
        r.add(rightclick());

        r.add(pause(10));
        r.add(swapto("aspect of the void"));
        r.add(pause(5));

        r.add(lookat( new float[]{ 23.2f, 19.6f }, new float[]{ -1.7f, 1.8f },new int[]{7, 9}, true, new float[]{ 0.66f, 0.77f }));
        r.add(rightclick());


        r.add(pause(10));
        r.add(swapto("tribal spear"));
        r.add(lookat( new float[]{ -18.9f, -19.4f }, new float[]{ 167.9f, 174.9f },new int[]{7, 9}, true, new float[]{ 0.66f, 0.77f }));
        r.add(pause(5));

        r.add(enablemodule("GhastRightClick", GhastRightClick::isEnabled, GhastRightClick::toggle));

        return r;
    }
}