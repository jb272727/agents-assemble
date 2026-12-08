package massim.javaagents.agents;

import eis.iilang.Action;
import massim.javaagents.MailService;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Solo three-block decoy: briefly expose D only while the complete return footprint is safe. */
public final class TurtleAntic2 extends TurtleAnt {
    private Point baitHome;
    public TurtleAntic2(String name, MailService mailbox) {
        super(name, mailbox, 3);
    }
    TurtleAntic2(String name, MailService mailbox, Agent owner) { super(name, mailbox, 3, owner); }
    @Override protected boolean needsSafeReturn() { return baitHome != null; }
    @Override protected void resetGuard() { baitHome = null; }

    @Override protected Action guard(Observation observation, LocalMap map, Point position,
                                     Point dispenser, Set<Point> armor) {
        if (map.sameTile(position, dispenser)) {
            baitHome = null;
            Action reaction = TurtleAnticGuard.react(observation, map, position, armor);
            if (!reaction.getName().equals("skip")) return reaction;

            Point gap = Arrays.stream(Direction.values()).map(d -> d.offset)
                    .filter(p -> !armor.contains(p)).findFirst().orElseThrow();
            // Move opposite the opening so no trailing block replaces us on D.
            Point retreat = Point.ZERO.subtract(gap);
            if (!map.fitsFootprint(position.add(retreat), armor, false)) return new Action("skip");
            Set<Point> home = footprint(Point.ZERO, armor);
            Set<Point> away = footprint(retreat, armor);
            // Departure requires proving the return safe now, including unseen intruders.
            // An agent can move after our departure AND before our next return action.
            if (reachable(observation, armor, difference(home, away), 2, map.topology())
                    || reachable(observation, armor, difference(away, home), 1, map.topology())) return new Action("skip");
            baitHome = dispenser;
            return Direction.toward(retreat).move();
        }

        Point home = map.relative(position, dispenser);
        if (home.distance(Point.ZERO) != 1) return null; // Ordinary travel or hazard recovery.
        if (map.fitsFootprint(dispenser, armor, false)
                && !reachable(observation, armor,
                        difference(footprint(home, armor), footprint(Point.ZERO, armor)), 1, map.topology())) {
            return Direction.toward(home).move();
        }
        // Never let the generic route planner attempt an unsafe return. If a failed
        // action let an enemy close in, try to cover the opening with a legal rotation.
        return TurtleAnticGuard.react(observation, map, position, armor);
    }

    private static Set<Point> footprint(Point center, Set<Point> armor) {
        Set<Point> result = new HashSet<>();
        result.add(center);
        for (Point block : armor) result.add(center.add(block));
        return result;
    }

    private static Set<Point> difference(Set<Point> required, Set<Point> occupied) {
        Set<Point> result = new HashSet<>(required);
        result.removeAll(occupied);
        return result;
    }

    /** Search back from needed cells; an unseen origin within reach also prevents departure. */
    private static boolean reachable(Observation observation, Set<Point> armor, Set<Point> targets, int turns,
                                     MapTopology topology) {
        Set<Point> obstacles = new HashSet<>();
        Set<Point> intruders = new HashSet<>();
        for (Observation.Thing thing : observation.things) {
            Point point = thing.position();
            if (thing.type().equals("obstacle")) obstacles.add(topology.key(point));
            // An unowned block might be carried by another agent. Do not use moving
            // occupants or our moving shell as permanent barriers to prove safety.
            if (thing.type().equals("entity") && !point.equals(Point.ZERO)
                    || thing.type().equals("block") && !armor.contains(point)) {
                intruders.add(topology.key(point));
            }
        }
        Queue<Point> open = new ArrayDeque<>();
        Map<Point, Integer> distances = new HashMap<>();
        for (Point target : targets) { Point key = topology.key(target); distances.put(key, 0); open.add(key); }
        int budget = observation.maximumEnemySpeed() * turns;
        while (!open.isEmpty()) {
            Point point = open.remove();
            int distance = distances.get(point);
            // A currently unobserved cell could contain an agent or a carried block.
            if (intruders.contains(point) || topology.distance(point, Point.ZERO) > observation.vision()) return true;
            if (distance >= budget) continue;
            for (Direction direction : Direction.values()) {
                Point next = topology.key(point.add(direction.offset));
                if (!obstacles.contains(next) && !distances.containsKey(next)) {
                    distances.put(next, distance + 1);
                    open.add(next);
                }
            }
        }
        return false;
    }
}
