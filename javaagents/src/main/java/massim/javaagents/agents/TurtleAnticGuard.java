package massim.javaagents.agents;

import eis.iilang.Action;
import eis.iilang.Identifier;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** One-turn, conservative gap selection; no enemy identity or persistent pursuit state. */
final class TurtleAnticGuard {
    static boolean threatened(Observation observation, LocalMap map, Set<Point> armor) {
        if (armor.size() != 3 || observation.team.isEmpty()) return false;
        List<Point> enemies = observation.things.stream()
                .filter(t -> t.type().equals("entity") && !t.position().equals(Point.ZERO)
                        && !t.details().equals(observation.team))
                .map(Observation.Thing::position).toList();
        return !enemies.isEmpty() && clearance(gap(armor), armor, armor, enemies, observation,
                observation.maximumEnemySpeed(), map.topology()) <= observation.maximumEnemySpeed();
    }
    static Action react(Observation observation, LocalMap map, Point position, Set<Point> armor) {
        if (armor.size() != 3 || observation.team.isEmpty()) return new Action("skip");
        List<Point> enemies = observation.things.stream()
                .filter(t -> t.type().equals("entity") && !t.position().equals(Point.ZERO)
                        && !t.details().equals(observation.team))
                .map(Observation.Thing::position).toList();
        if (enemies.isEmpty()) return new Action("skip");
        int speed = observation.maximumEnemySpeed();
        Point gap = gap(armor);
        if (clearance(gap, armor, armor, enemies, observation, speed, map.topology()) > speed) return new Action("skip");

        Action best = new Action("skip");
        int bestClearance = -1;
        for (boolean clockwise : new boolean[]{true, false}) {
            Set<Point> rotated = LocalMap.rotate(armor, clockwise);
            if (!map.fitsFootprint(position, rotated, false)) continue;
            int clearance = clearance(gap(rotated), armor, rotated, enemies, observation, speed, map.topology());
            if (clearance > bestClearance) {
                bestClearance = clearance;
                best = new Action("rotate", new Identifier(clockwise ? "cw" : "ccw"));
            }
        }
        return best;
    }

    private static Point gap(Set<Point> armor) {
        return Arrays.stream(Direction.values()).map(d -> d.offset)
                .filter(p -> !armor.contains(p)).findFirst().orElseThrow();
    }

    /** Unseen cells are treated as traversable: do not claim safety from an unknown obstacle. */
    private static int clearance(Point gap, Set<Point> oldArmor, Set<Point> newArmor,
                                 List<Point> enemies, Observation observation, int speed, MapTopology topology) {
        int minimum = speed + 1;
        for (Point enemy : enemies) {
            Set<Point> blocked = new HashSet<>();
            newArmor.forEach(p -> blocked.add(topology.key(p)));
            blocked.add(Point.ZERO);
            for (Observation.Thing thing : observation.things) {
                if (thing.position().equals(enemy)) continue;
                if (thing.type().equals("obstacle") || thing.type().equals("entity")
                        || thing.type().equals("block") && !oldArmor.contains(thing.position())) {
                    blocked.add(topology.key(thing.position()));
                }
            }
            Queue<Point> open = new ArrayDeque<>();
            Map<Point, Integer> distances = new HashMap<>();
            open.add(topology.key(enemy));
            distances.put(topology.key(enemy), 0);
            while (!open.isEmpty()) {
                Point point = open.remove();
                int distance = distances.get(point);
                if (point.equals(topology.key(gap))) { minimum = Math.min(minimum, distance); break; }
                if (distance >= speed) continue;
                for (Direction direction : Direction.values()) {
                    Point next = topology.key(point.add(direction.offset));
                    if (!blocked.contains(next) && !distances.containsKey(next)) {
                        distances.put(next, distance + 1);
                        open.add(next);
                    }
                }
            }
        }
        return minimum;
    }
}
