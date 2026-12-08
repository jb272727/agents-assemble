package massim.javaagents.agents;

import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Small, bounded assembly plans. Routes are searched afresh; there is no plan cache. */
final class AssemblyPlan {
    record Part(Observation.Requirement requirement, Point parent) {}
    record Delivery(Point dispenser, Point pickup, Point destination, Point blockOffset, int turns) {}

    final Observation.Task task;
    final Point goal;
    final Observation.Requirement root;
    final List<Part> parts;
    final Delivery base;

    private AssemblyPlan(Observation.Task task, Point goal, Observation.Requirement root,
                         List<Part> parts, Delivery base) {
        this.task = task; this.goal = goal; this.root = root; this.parts = List.copyOf(parts); this.base = base;
    }

    static AssemblyPlan at(Observation.Task task, Point goal, Point builder, LocalMap map, long deadline) {
        if (task.requirements().size() < 2 || task.shape().size() != task.requirements().size()
                || task.shape().contains(Point.ZERO) || !map.fitsFootprint(goal, task.shape(), false)) return null;
        // A delivered part must not seal a source needed by a later courier trip.
        if (map.dispenserType(goal) != null || task.shape().stream().anyMatch(p -> map.dispenserType(goal.add(p)) != null)) return null;
        List<Observation.Requirement> roots = task.requirements().stream()
                .filter(r -> r.offset().distance(Point.ZERO) == 1)
                .sorted(Comparator.comparingInt((Observation.Requirement r) -> r.offset().x())
                        .thenComparingInt(r -> r.offset().y())).toList();
        for (Observation.Requirement root : roots) {
            if (System.nanoTime() >= deadline) break;
            Set<Point> built = new LinkedHashSet<>(Set.of(root.offset()));
            List<Part> parts = new ArrayList<>();
            while (built.size() < task.requirements().size()) {
                boolean added = false;
                for (Observation.Requirement requirement : task.requirements()) {
                    if (built.contains(requirement.offset())) continue;
                    Point parent = built.stream().filter(p -> p.distance(requirement.offset()) == 1).findFirst().orElse(null);
                    if (parent == null) continue;
                    // A courier must still have a cardinal standing cell at delivery time.
                    boolean accessible = Arrays.stream(Direction.values())
                            .map(d -> requirement.offset().subtract(d.offset))
                            .anyMatch(p -> !p.equals(Point.ZERO) && !built.contains(p));
                    if (!accessible) continue;
                    parts.add(new Part(requirement, parent));
                    built.add(requirement.offset());
                    added = true;
                    break;
                }
                if (!added) break;
            }
            if (built.size() != task.requirements().size()) continue;
            Delivery base = delivery(map, builder, root.blockType(), goal, root.offset(), deadline);
            if (base != null) return new AssemblyPlan(task, goal, root, parts, base);
        }
        return null;
    }

    static Delivery delivery(LocalMap map, Point start, String type, Point destination, Point blockOffset, long deadline) {
        record Pickup(Point dispenser, Point position, int estimate) {}
        List<Pickup> pickups = new ArrayList<>();
        for (Point dispenser : map.collectionSources(type)) {
            for (Direction direction : Direction.values()) {
                Point pickup = dispenser.subtract(direction.offset);
                if (map.fits(pickup, null, false)) pickups.add(new Pickup(dispenser, pickup,
                        map.distance(start, pickup) + map.distance(pickup, destination)));
            }
        }
        pickups.sort(Comparator.comparingInt(Pickup::estimate).thenComparingInt(p -> p.position().x())
                .thenComparingInt(p -> p.position().y()));
        Delivery best = null;
        for (Pickup pickup : pickups) {
            if (System.nanoTime() >= deadline || best != null && pickup.estimate() + 2 >= best.turns()) break;
            Route fetch = map.route(start, null, Set.of(pickup.position()), null, false, deadline);
            if (fetch == null) continue;
            Route deliver = map.collectionView(pickup.dispenser()).route(pickup.position(), map.relative(pickup.position(), pickup.dispenser()),
                    Set.of(destination), blockOffset, false, deadline);
            if (deliver == null) continue;
            int turns = fetch.distance() + deliver.distance() + 1 + Math.max(0, map.collectionWait(pickup.dispenser()) - fetch.distance());
            if (best == null || turns < best.turns()) {
                best = new Delivery(pickup.dispenser(), pickup.position(), destination, blockOffset, turns);
            }
        }
        return best;
    }
}
