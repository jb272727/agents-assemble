package massim.javaagents.agents;

import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Small, bounded assembly plans. Routes are searched afresh; there is no plan cache. */
final class AssemblyPlan {
    record Part(Observation.Requirement requirement, Point parent) {}
    record Delivery(Point dispenser, Point pickup, Point destination, Point blockOffset, int turns, int fetchTurns, int loadedTurns) {
        Delivery(Point dispenser, Point pickup, Point destination, Point blockOffset, int turns) {
            this(dispenser, pickup, destination, blockOffset, turns, 0, turns);
        }
    }
    record Assignment(int index, String courier, Delivery delivery, Point staging, int arrival) {}
    record Schedule(List<Assignment> assignments, int turns) {
        Schedule { assignments = List.copyOf(assignments); }
    }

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
        return at(task, goal, builder, map, Map.of(), deadline);
    }

    static AssemblyPlan at(Observation.Task task, Point goal, Point builder, LocalMap map,
                           Map<Point, String> stock, long deadline) {
        if (task.requirements().size() < 2 || task.shape().size() != task.requirements().size()
                || task.shape().contains(Point.ZERO) || !map.fitsFootprint(goal, task.shape(), false)) return null;
        // A delivered part must not seal a source needed by a later courier trip.
        if (map.dispenserType(goal) != null || task.shape().stream().anyMatch(p -> map.dispenserType(goal.add(p)) != null)) return null;
        List<Observation.Requirement> roots = task.requirements().stream()
                .filter(r -> r.offset().distance(Point.ZERO) == 1)
                .sorted(Comparator.comparingInt((Observation.Requirement r) -> r.offset().x())
                        .thenComparingInt(r -> r.offset().y())).toList();
        for (Observation.Requirement root : roots) {
            if (!map.canSearch(deadline)) break;
            if (!stock.isEmpty() && (!stock.containsKey(root.offset()) || stock.entrySet().stream()
                    .anyMatch(e -> task.requirements().stream().noneMatch(r -> r.offset().equals(e.getKey()) && r.blockType().equals(e.getValue()))))) continue;
            Set<Point> built = new LinkedHashSet<>(stock.keySet());
            built.add(root.offset());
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
            Delivery base;
            if (stock.isEmpty()) base = delivery(map, builder, root.blockType(), goal, root.offset(), deadline);
            else {
                Route route = map.routeFootprint(builder, stock.keySet(), Set.of(goal), stock.keySet(), false, deadline);
                base = route == null ? null : new Delivery(builder.add(root.offset()), builder, goal, root.offset(), route.distance());
            }
            if (base != null) return new AssemblyPlan(task, goal, root, parts, base);
        }
        return null;
    }

    /** Assign every remaining block, including exact later trips when a courier is reused. */
    static Schedule schedule(AssemblyPlan plan, int first, int builderReady, List<MapSyncManager.Peer> peers,
                             Map<Integer, Assignment> fixed, Map<String, Point> carried,
                             Map<String, String> stockTypes, LocalMap map, long deadline) {
        record Candidate(MapSyncManager.Peer peer, Point start, Point destination, Point offset, int lowerBound) {}
        Map<String, Point> positions = new HashMap<>();
        Map<String, Integer> availableAt = new HashMap<>();
        List<Assignment> result = new ArrayList<>();
        Set<Point> occupied = new HashSet<>(plan.task.shape());
        // Already assembled stock plus the builder must stay out of all courier routes.
        for (int i = first; i < plan.parts.size(); i++) occupied.remove(plan.parts.get(i).requirement().offset());
        occupied.add(Point.ZERO);
        Set<Point> parking = new HashSet<>();
        int finished = builderReady;
        for (int index = first; index < plan.parts.size(); index++) {
            if (!map.canSearch(deadline)) return null;
            Part part = plan.parts.get(index);
            Assignment keep = fixed.get(index);
            List<Candidate> candidates = new ArrayList<>();
            for (MapSyncManager.Peer peer : peers) {
                if (keep != null && !keep.courier().equals(peer.name())) continue;
                if (!positions.containsKey(peer.name()) && stockTypes.containsKey(peer.name())
                        && !stockTypes.get(peer.name()).equals(part.requirement().blockType())) continue;
                Point start = positions.getOrDefault(peer.name(), peer.position());
                Point stock = positions.containsKey(peer.name()) ? null : carried.get(peer.name());
                for (Direction side : Direction.values()) {
                    Point standing = part.requirement().offset().subtract(side.offset);
                    if (occupied.contains(standing)) continue;
                    Point destination = plan.goal.add(standing);
                    int trip = stock != null ? map.distance(start, destination) : map.collectionSources(part.requirement().blockType()).stream()
                            .mapToInt(d -> map.distance(start, d) + map.distance(d, destination)).min().orElse(Integer.MAX_VALUE / 4);
                    candidates.add(new Candidate(peer, start, destination, side.offset,
                            availableAt.getOrDefault(peer.name(), 0) + trip));
                }
            }
            candidates.sort(Comparator.comparingInt(Candidate::lowerBound).thenComparing(c -> c.peer().name())
                    .thenComparingInt(c -> c.offset().x()).thenComparingInt(c -> c.offset().y()));
            Assignment best = null;
            int bestReady = Integer.MAX_VALUE;
            for (Candidate candidate : candidates) {
                if (!map.canSearch(deadline) || best != null && candidate.lowerBound() >= bestReady) break;
                Point stock = positions.containsKey(candidate.peer().name()) ? null : carried.get(candidate.peer().name());
                LocalMap view = map.forPeer(candidate.start(), stock == null ? Set.of() : Set.of(stock));
                view.blockForPlanning(occupied.stream().map(plan.goal::add).toList());
                if (!view.fits(candidate.destination(), candidate.offset(), false)) continue;
                Delivery delivery;
                if (stock == null) delivery = delivery(view, candidate.start(), part.requirement().blockType(),
                        candidate.destination(), candidate.offset(), deadline);
                else {
                    Route route = view.route(candidate.start(), stock, Set.of(candidate.destination()), candidate.offset(), false, deadline);
                    delivery = route == null ? null : new Delivery(candidate.start().add(stock), candidate.start(),
                            candidate.destination(), candidate.offset(), route.distance());
                }
                if (delivery == null) continue;
                Point staging = staging(plan, delivery, parking, view);
                if (staging == null) continue;
                if (index > first) {
                    Point loadedStart = stock == null ? delivery.pickup() : candidate.start();
                    Point loadedOffset = stock == null ? view.relative(delivery.pickup(), delivery.dispenser()) : stock;
                    LocalMap loaded = view.collectionView(delivery.dispenser());
                    Route park = loaded.route(loadedStart, loadedOffset, Set.of(staging), candidate.offset(), false, deadline);
                    Route arrive = park == null ? null : loaded.route(staging, candidate.offset(), Set.of(delivery.destination()), candidate.offset(), false, deadline);
                    if (arrive == null) continue;
                    int loadedTurns = park.distance() + arrive.distance();
                    delivery = new Delivery(delivery.dispenser(), delivery.pickup(), delivery.destination(), delivery.blockOffset(),
                            delivery.fetchTurns() + loadedTurns, delivery.fetchTurns(), loadedTurns);
                }
                int ready = availableAt.getOrDefault(candidate.peer().name(), 0) + delivery.turns();
                if (best == null || ready < bestReady) {
                    bestReady = ready;
                    best = new Assignment(index, candidate.peer().name(), delivery, staging, Math.max(finished, ready) + 8);
                }
                // A feasible near-best trip is sufficient; preserve nodes for the other blocks.
                if (best != null) break;
            }
            if (best == null) return null;
            result.add(best);
            finished = best.arrival();
            availableAt.put(best.courier(), finished + 1);
            positions.put(best.courier(), best.delivery().destination());
            parking.add(best.staging()); parking.add(best.staging().add(best.delivery().blockOffset()));
            occupied.add(part.requirement().offset());
        }
        return new Schedule(result, finished + 2);
    }

    private static Point staging(AssemblyPlan plan, Delivery delivery, Set<Point> reserved, LocalMap map) {
        Set<Point> structure = new HashSet<>(plan.task.shape()); structure.add(Point.ZERO);
        return java.util.stream.IntStream.rangeClosed(-6, 6).boxed().flatMap(x -> java.util.stream.IntStream.rangeClosed(-6, 6)
                        .mapToObj(y -> plan.goal.add(new Point(x, y))))
                .filter(p -> !structure.contains(map.relative(plan.goal, p))
                        && !structure.contains(map.relative(plan.goal, p.add(delivery.blockOffset())))
                        && reserved.stream().noneMatch(r -> map.sameTile(r, p) || map.sameTile(r, p.add(delivery.blockOffset())))
                        && map.fits(p, delivery.blockOffset(), false))
                .min(Comparator.comparingInt((Point p) -> map.distance(p, delivery.destination()))
                        .thenComparingInt(Point::x).thenComparingInt(Point::y)).orElse(null);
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
            if (!map.canSearch(deadline) || best != null && pickup.estimate() + 2 >= best.turns()) break;
            Route fetch = map.route(start, null, Set.of(pickup.position()), null, false, deadline);
            if (fetch == null) continue;
            Route deliver = map.collectionView(pickup.dispenser()).route(pickup.position(), map.relative(pickup.position(), pickup.dispenser()),
                    Set.of(destination), blockOffset, false, deadline);
            if (deliver == null) continue;
            int turns = fetch.distance() + deliver.distance() + 1 + Math.max(0, map.collectionWait(pickup.dispenser()) - fetch.distance());
            if (best == null || turns < best.turns()) {
                best = new Delivery(pickup.dispenser(), pickup.position(), destination, blockOffset, turns, turns - deliver.distance(), deliver.distance());
            }
        }
        return best;
    }
}
