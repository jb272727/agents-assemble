package massim.javaagents.agents;

import eis.iilang.Action;
import eis.iilang.Identifier;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** A refill pose with the missing side facing D, followed by a return to the original shell pose. */
record TurtleRebuildPlan(Point pickup, Set<Point> before, Set<Point> restored) {
    static TurtleRebuildPlan select(LocalMap map, Point position, Set<Point> armor, Point dispenser,
                                    Set<Point> restored, Point releasedSide, long deadline) {
        Set<Point> remaining = new HashSet<>(restored);
        remaining.remove(releasedSide);
        Set<Point> before = Set.copyOf(remaining);
        Point front = releasedSide;
        TurtleRebuildPlan best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int turns = 0; turns < 4 && System.nanoTime() < deadline; turns++) {
            Point pickup = dispenser.subtract(front);
            Set<Point> replenished = new HashSet<>(before);
            replenished.add(front);
            Set<Point> after = Set.copyOf(replenished);
            Route outgoing = map.routeFootprint(position, armor, Set.of(pickup), before, false, deadline);
            Route returning = outgoing == null ? null
                    : map.routeFootprint(pickup, after, Set.of(dispenser), restored, false, deadline);
            if (returning != null && outgoing.distance() + returning.distance() < bestCost) {
                bestCost = outgoing.distance() + returning.distance();
                best = new TurtleRebuildPlan(pickup, before, restored);
            }
            before = LocalMap.rotate(before, true);
            front = front.rotate(true);
        }
        return best;
    }

    /** Returns null only when blocked; the caller retains this plan and retries from confirmed state. */
    Action next(Observation observation, LocalMap map, Point position, Set<Point> armor,
                Point dispenser, String type, long deadline) {
        Route route;
        if (armor.size() == restored.size()) {
            route = map.routeFootprint(position, armor, Set.of(dispenser), restored, false, deadline);
        } else if (!map.sameTile(position, pickup) || !armor.equals(before)) {
            route = map.routeFootprint(position, armor, Set.of(pickup), before, false, deadline);
        } else {
            Point front = map.relative(position, dispenser);
            String direction = Direction.toward(front).name;
            if (observation.blockAt(front)) {
                return observation.blockAt(front, type) && !observation.attached.contains(front)
                        ? new Action("attach", new Identifier(direction)) : new Action("skip");
            }
            return new Action("request", new Identifier(direction));
        }
        return route == null ? null : route.firstAction();
    }
}
