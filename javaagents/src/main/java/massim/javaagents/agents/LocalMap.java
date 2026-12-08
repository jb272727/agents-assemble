package massim.javaagents.agents;

import eis.iilang.Action;
import eis.iilang.Identifier;

import java.util.*;

/** An agent's private coordinates. Unknown cells are discovered by walking through visible cells. */
final class LocalMap {
    record Point(int x, int y) {
        static final Point ZERO = new Point(0, 0);
        Point add(Point other) { return new Point(x + other.x, y + other.y); }
        Point subtract(Point other) { return new Point(x - other.x, y - other.y); }
        Point rotate(boolean clockwise) { return clockwise ? new Point(-y, x) : new Point(y, -x); }
        int distance(Point other) { return Math.abs(x - other.x) + Math.abs(y - other.y); }
    }

    enum Direction {
        N("n", 0, -1), E("e", 1, 0), S("s", 0, 1), W("w", -1, 0);
        final String name;
        final Point offset;
        Direction(String name, int x, int y) { this.name = name; this.offset = new Point(x, y); }
        Action move() { return new Action("move", new Identifier(name)); }
        static Direction toward(Point offset) {
            return Arrays.stream(values()).filter(d -> d.offset.equals(offset)).findFirst().orElseThrow();
        }
    }

    private static final int MAX_SEARCH_NODES = 1500;
    private static final int EXPLORATION_TARGETS = 48;
    private static final int GOAL_MEMORY_STEPS = 5;
    private static final class Cell {
        int step = -1;
        boolean obstacle;
        boolean occupied;
        boolean marked;
        boolean goal;
        boolean role;
        boolean conflict;
        String dispenser;
        Cell copy() {
            Cell result = new Cell();
            result.step = step;
            result.obstacle = obstacle; result.occupied = occupied; result.marked = marked;
            result.goal = goal; result.role = role; result.conflict = conflict; result.dispenser = dispenser;
            return result;
        }
    }
    record Tile(Point point, int step, boolean obstacle, boolean occupied, boolean marked,
                boolean goal, boolean role, String dispenser, boolean conflict) {}
    record Pose(Point position, Set<Point> blocks) {}
    record Route(Action firstAction, int distance) {}
    private record Node(Pose pose, int cost, int estimate, Action firstAction, long order) {}

    private final Map<Point, Cell> cells = new HashMap<>();
    private final Map<Point, Cell> ownCells = new HashMap<>();
    private final Map<Point, String> dispenserHints = new HashMap<>();
    private final Set<Point> visited = new HashSet<>();
    private final Set<Point> ownVisited = new HashSet<>();
    private Set<Point> ownFootprint = Set.of();
    private Set<Point> currentBlocks = Set.of();
    private Point anchor = Point.ZERO;
    private int currentStep = -1;
    private MapTopology topology = MapTopology.UNKNOWN;
    private Direction heading = Direction.N;

    void setHeading(Direction heading) { this.heading = heading; }

    void clear() {
        cells.clear();
        ownCells.clear();
        dispenserHints.clear();
        visited.clear();
        ownVisited.clear();
        ownFootprint = Set.of();
        currentBlocks = Set.of();
        anchor = Point.ZERO;
        currentStep = -1;
        topology = MapTopology.UNKNOWN;
    }

    void dropShared() {
        topology = MapTopology.UNKNOWN;
        cells.clear();
        ownCells.forEach((p, c) -> cells.put(p, c.copy()));
        visited.clear(); visited.addAll(ownVisited);
        dispenserHints.clear();
        refreshOwnFootprint();
    }

    void setTopology(MapTopology next) {
        if (topology.equals(next)) return;
        topology = next;
        List<Tile> previous = snapshot();
        cells.clear();
        merge(previous, Point.ZERO);
        visited.clear(); ownVisited.forEach(p -> visited.add(topology.key(p)));
        refreshOwnFootprint();
    }

    MapTopology topology() { return topology; }
    Point relative(Point from, Point to) { return topology.relative(from, to); }
    boolean sameTile(Point a, Point b) { return topology.key(a).equals(topology.key(b)); }
    int distance(Point a, Point b) { return topology.distance(a, b); }
    Point near(Point point) { return topology.near(point, anchor); }

    private void refreshOwnFootprint() {
        Set<Point> owned = new HashSet<>();
        owned.add(topology.key(anchor));
        currentBlocks.forEach(p -> owned.add(topology.key(anchor.add(p))));
        ownFootprint = Set.copyOf(owned);
    }

    List<Tile> snapshot() {
        List<Tile> result = new ArrayList<>(cells.size());
        cells.forEach((p, c) -> result.add(new Tile(p, c.step, c.obstacle, c.occupied, c.marked,
                c.goal, c.role, c.dispenser, c.conflict)));
        return result;
    }

    void merge(Collection<Tile> incoming, Point offset) {
        for (Tile tile : incoming) {
            Point point = topology.key(tile.point.add(offset));
            Cell existing = cells.get(point);
            if (existing != null && existing.step > tile.step) continue;
            Cell cell = new Cell();
            cell.step = tile.step; cell.obstacle = tile.obstacle; cell.occupied = tile.occupied;
            cell.marked = tile.marked; cell.goal = tile.goal; cell.role = tile.role;
            cell.dispenser = tile.dispenser; cell.conflict = tile.conflict;
            if (existing != null && existing.step == tile.step) {
                cell.conflict |= existing.conflict || existing.obstacle != cell.obstacle
                        || existing.goal != cell.goal || existing.role != cell.role
                        || !Objects.equals(existing.dispenser, cell.dispenser);
                cell.occupied |= existing.occupied;
                cell.marked |= existing.marked;
            }
            cells.put(point, cell);
        }
    }

    void observe(Observation observation, Point position, Point carriedBlock) {
        observeFootprint(observation, position, footprint(carriedBlock));
    }

    void observeFootprint(Observation observation, Point position, Set<Point> blocks) {
        anchor = position;
        currentStep = observation.step;
        currentBlocks = Set.copyOf(blocks);
        refreshOwnFootprint();
        Map<Point, Cell> visible = new HashMap<>();
        int vision = observation.vision();
        for (int x = -vision; x <= vision; x++) {
            for (int y = -vision + Math.abs(x); y <= vision - Math.abs(x); y++) {
                Cell cell = new Cell(); cell.step = currentStep;
                visible.put(position.add(new Point(x, y)), cell);
            }
        }
        for (Observation.Thing thing : observation.things) {
            Point point = position.add(thing.position());
            Cell cell = visible.computeIfAbsent(point, ignored -> new Cell());
            cell.step = currentStep;
            switch (thing.type()) {
                case "obstacle" -> cell.obstacle = true;
                case "block", "entity" -> {
                    cell.occupied = true;
                }
                case "marker" -> cell.marked = true;
                case "dispenser" -> cell.dispenser = thing.details();
                default -> { }
            }
        }
        visible.get(position).occupied = true;
        blocks.forEach(p -> visible.computeIfAbsent(position.add(p), ignored -> new Cell()).occupied = true);
        observation.roleZones.forEach(p -> visible.computeIfAbsent(position.add(p), ignored -> new Cell()).role = true);
        observation.goalZones.forEach(p -> visible.computeIfAbsent(position.add(p), ignored -> new Cell()).goal = true);
        visible.forEach((p, c) -> {
            c.step = currentStep;
            ownCells.put(p, c.copy());
            // A current direct observation resolves any older imported disagreement.
            cells.put(topology.key(p), c.copy());
        });
        Set<Point> seen = new HashSet<>();
        visible.keySet().forEach(p -> seen.add(topology.key(p)));
        dispenserHints.keySet().removeIf(p -> seen.contains(topology.key(p)));
        ownVisited.add(position);
        visited.add(topology.key(position));
    }

    Set<Point> roles() { return matching(c -> c.role); }
    Set<Point> goals() { return matching(c -> c.goal && c.step >= currentStep - GOAL_MEMORY_STEPS); }
    Set<Point> dispensers(String type) {
        Set<Point> result = matching(c -> type.equals(c.dispenser));
        dispenserHints.forEach((p, t) -> { if (type.equals(t)) result.add(near(p)); });
        return result;
    }
    Set<Point> dispensers() {
        Set<Point> result = matching(c -> c.dispenser != null);
        dispenserHints.keySet().forEach(p -> result.add(near(p)));
        return result;
    }
    String dispenserType(Point point) {
        Cell cell = cells.get(topology.key(point));
        if (cell != null && cell.dispenser != null) return cell.dispenser;
        return dispenserHints.entrySet().stream().filter(e -> sameTile(e.getKey(), point))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    void rememberDispenser(Point point, String type) {
        dispenserHints.put(point, type);
    }

    private Set<Point> matching(java.util.function.Predicate<Cell> predicate) {
        Set<Point> result = new HashSet<>();
        cells.forEach((p, c) -> { if (!c.conflict && predicate.test(c)) result.add(near(p)); });
        return result;
    }

    boolean marked(Point position, Point block) {
        return markedFootprint(position, footprint(block));
    }

    boolean markedFootprint(Point position, Set<Point> blocks) {
        return marked(position) || blocks.stream().anyMatch(p -> marked(position.add(p)));
    }

    private boolean marked(Point point) {
        Cell cell = cells.get(topology.key(point));
        return cell != null && cell.step == currentStep && cell.marked;
    }

    boolean fits(Point position, Point block, boolean allowMarkers) {
        return fitsFootprint(position, footprint(block), allowMarkers);
    }

    boolean fitsFootprint(Point position, Set<Point> blocks, boolean allowMarkers) {
        Set<Point> footprint = new HashSet<>();
        footprint.add(topology.key(position));
        blocks.forEach(p -> footprint.add(topology.key(position.add(p))));
        return footprint.size() == blocks.size() + 1 && free(position, allowMarkers)
                && blocks.stream().allMatch(p -> free(position.add(p), allowMarkers));
    }

    private boolean free(Point point, boolean allowMarkers) {
        Point key = topology.key(point);
        Cell cell = cells.get(key);
        return cell != null && !cell.conflict && !cell.obstacle
                && (cell.step != currentStep || !cell.occupied || ownFootprint.contains(key))
                && (allowMarkers || !marked(point));
    }

    boolean obstacle(Point point) {
        Cell cell = cells.get(topology.key(point));
        return cell != null && cell.obstacle;
    }

    Route explore(Point position, Point block, Direction heading, long deadline) {
        return exploreFootprint(position, footprint(block), heading, deadline);
    }

    Route exploreFootprint(Point position, Set<Point> blocks, Direction heading, long deadline) {
        Comparator<Point> preference = Comparator.comparingInt((Point p) -> distance(position, p))
                .thenComparingInt(p -> -(p.x - position.x) * heading.offset.x
                        - (p.y - position.y) * heading.offset.y)
                .thenComparingInt(Point::x).thenComparingInt(Point::y);
        Set<Point> targets = new LinkedHashSet<>();
        cells.keySet().stream().filter(p -> !visited.contains(p) && fitsFootprint(p, blocks, false)).map(this::near)
                .sorted(preference).limit(EXPLORATION_TARGETS).forEach(targets::add);
        return routeFootprint(position, blocks, targets, null, false, deadline);
    }

    Route escape(Point position, Point block, long deadline) {
        return escapeFootprint(position, footprint(block), deadline);
    }

    /** Follow an aligned remote hint through known free frontier cells until the target is visible. */
    Route approachFootprint(Point position, Set<Point> blocks, Point target, long deadline) {
        List<Point> frontier = cells.keySet().stream()
                .filter(p -> distance(p, target) < distance(position, target) && fitsFootprint(p, blocks, false))
                .map(this::near).sorted(Comparator.comparingInt((Point p) -> distance(p, target))
                        .thenComparingInt(p -> distance(position, p)).thenComparingInt(Point::x).thenComparingInt(Point::y))
                .limit(16).toList();
        for (Point point : frontier) {
            Route route = routeFootprint(position, blocks, Set.of(point), null, false, deadline);
            if (route != null && route.firstAction() != null) return route;
        }
        return null;
    }

    Route escapeFootprint(Point position, Set<Point> blocks, long deadline) {
        Set<Point> targets = new HashSet<>();
        cells.keySet().stream().filter(p -> fitsFootprint(p, blocks, false)).forEach(targets::add);
        // A zero heuristic avoids comparing every search node with every safe cell.
        return search(position, blocks, targets, null, true, true, deadline);
    }

    Route route(Point start, Point block, Set<Point> targets, Point requiredBlock,
                boolean allowMarkers, long deadline) {
        return routeFootprint(start, footprint(block), targets,
                requiredBlock == null ? null : footprint(requiredBlock), allowMarkers, deadline);
    }

    Route routeFootprint(Point start, Set<Point> blocks, Set<Point> targets, Set<Point> requiredBlocks,
                         boolean allowMarkers, long deadline) {
        return search(start, blocks, targets, requiredBlocks, allowMarkers, false, deadline);
    }

    /** A* includes quarter-turns so a carried block can fit around corners. */
    private Route search(Point start, Set<Point> blocks, Set<Point> targets, Set<Point> requiredBlocks,
                         boolean allowMarkers, boolean escaping, long deadline) {
        if (targets.isEmpty() || System.nanoTime() >= deadline) return null;
        Set<Point> canonicalTargets = new HashSet<>();
        targets.forEach(p -> canonicalTargets.add(topology.key(p)));
        targets = canonicalTargets;
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt(Node::estimate)
                .thenComparingLong(Node::order));
        Map<Pose, Integer> costs = new HashMap<>();
        Pose initial = new Pose(topology.key(start), Set.copyOf(blocks));
        long order = 0;
        costs.put(initial, 0);
        open.add(new Node(initial, 0, heuristic(start, targets, escaping), null, order++));
        int expanded = 0;
        while (!open.isEmpty() && expanded++ < MAX_SEARCH_NODES && System.nanoTime() < deadline) {
            Node current = open.remove();
            if (current.cost != costs.get(current.pose)) continue;
            Pose pose = current.pose;
            if (targets.contains(pose.position) && (requiredBlocks == null || requiredBlocks.equals(pose.blocks))
                    && (!escaping || !markedFootprint(pose.position, pose.blocks))) {
                return new Route(current.firstAction, current.cost);
            }
            for (int i = 0; i < Direction.values().length; i++) {
                Direction direction = Direction.values()[(heading.ordinal() + i) % Direction.values().length];
                Point next = topology.key(pose.position.add(direction.offset));
                if (fitsFootprint(next, pose.blocks, allowMarkers)) {
                    offer(open, costs, current, new Pose(next, pose.blocks), direction.move(),
                            targets, escaping, order++);
                }
            }
            if (!pose.blocks.isEmpty()) {
                for (boolean clockwise : new boolean[]{true, false}) {
                    Set<Point> rotated = rotate(pose.blocks, clockwise);
                    if (fitsFootprint(pose.position, rotated, allowMarkers)) {
                        offer(open, costs, current, new Pose(pose.position, rotated),
                                new Action("rotate", new Identifier(clockwise ? "cw" : "ccw")),
                                targets, escaping, order++);
                    }
                }
            }
        }
        return null;
    }

    static Set<Point> rotate(Set<Point> blocks, boolean clockwise) {
        Set<Point> rotated = new HashSet<>();
        blocks.forEach(p -> rotated.add(p.rotate(clockwise)));
        return Set.copyOf(rotated);
    }

    private static Set<Point> footprint(Point block) { return block == null ? Set.of() : Set.of(block); }

    private void offer(PriorityQueue<Node> open, Map<Pose, Integer> costs, Node previous,
                              Pose next, Action action, Set<Point> targets, boolean escaping, long order) {
        int cost = previous.cost + 1;
        if (cost >= costs.getOrDefault(next, Integer.MAX_VALUE)) return;
        costs.put(next, cost);
        open.add(new Node(next, cost, cost + heuristic(next.position, targets, escaping),
                previous.firstAction == null ? action : previous.firstAction, order));
    }

    private int heuristic(Point point, Set<Point> targets, boolean escaping) {
        if (escaping) return 0;
        int distance = Integer.MAX_VALUE;
        for (Point target : targets) distance = Math.min(distance, distance(point, target));
        return distance;
    }
}
