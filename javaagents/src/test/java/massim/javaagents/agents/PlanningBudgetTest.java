package massim.javaagents.agents;

import eis.iilang.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;
import static massim.javaagents.agents.MapTeamTest.check;

/** The benchmark's work budget must survive exhaustion, planning copies, and duplicate snapshots. */
public final class PlanningBudgetTest {
    public static void main(String[] args) {
        System.setProperty("mukki.searchNodesPerTurn", "20");
        check(LocalMap.planningDeadline(35_000_000L) - System.nanoTime() <= 35_000_000L,
                "A configured node allowance must not disable the live wall-clock allowance");
        LocalMap map = new LocalMap();
        Observation current = observation(0);
        map.observeFootprint(current, Point.ZERO, Set.of());
        check(map.route(Point.ZERO, null, Set.of(new Point(0, 4)), null, false, Long.MAX_VALUE) != null, "Budget permits a short route");
        map.decisionView(100).route(Point.ZERO, null, Set.of(new Point(50, 50)), null, false, Long.MAX_VALUE);
        check(map.route(Point.ZERO, null, Set.of(new Point(1, 0)), null, false, Long.MAX_VALUE) != null,
                "Exhausting admission estimates must not consume the scoring allowance");
        map.forPeer(Point.ZERO, Set.of()).route(Point.ZERO, null, Set.of(new Point(50, 50)), null, false, Long.MAX_VALUE);
        check(map.route(Point.ZERO, null, Set.of(new Point(0, 1)), null, false, Long.MAX_VALUE) == null,
                "A copied planning view must consume the same finite allowance");
        map.observeFootprint(current, Point.ZERO, Set.of());
        check(map.route(Point.ZERO, null, Set.of(new Point(0, 1)), null, false, Long.MAX_VALUE) == null,
                "Duplicate same-step snapshots must not reset an exhausted allowance");
        map.observeFootprint(observation(1), Point.ZERO, Set.of());
        check(map.route(Point.ZERO, null, Set.of(new Point(0, 1)), null, false, Long.MAX_VALUE) != null,
                "A new simulation turn replenishes the search allowance");
        System.out.println("Planning work-budget checks passed: exhaustion, shared planning views, duplicate snapshots, and reset.");
    }
    private static Observation observation(int step) {
        return new Observation(List.of(new Percept("step", new Numeral(step)), MapTeamTest.role(7),
                new Percept("role", new Identifier("worker"))));
    }
}
