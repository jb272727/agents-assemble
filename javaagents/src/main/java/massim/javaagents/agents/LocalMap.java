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
    private static final class Cell {
        boolean obstacle;
        boolean occupied;
        boolean marked;
        boolean goal;
        boolean role;
        String dispenser;
    }
    record Pose(Point position, Point block) {}
    record Route(Action firstAction, int distance) {}
    private record Node(Pose pose, int cost, int estimate, Action firstAction, long order) {}

    private final Map<Point, Cell> cells = new HashMap<>();
    private final Set<Point> visited = new HashSet<>();
    private Direction heading = Direction.N;

    void setHeading(Direction heading) { this.heading = heading; }

    void clear() {
        cells.clear();
        visited.clear();
    }

    void observe(Observation observation, Point position, Point carriedBlock) {
        int vision = observation.vision();
        for (int x = -vision; x <= vision; x++) {
            for (int y = -vision + Math.abs(x); y <= vision - Math.abs(x); y++) {
                cells.put(position.add(new Point(x, y)), new Cell());
            }
        }
        for (Observation.Thing thing : observation.things) {
            Point point = position.add(thing.position());
            Cell cell = cells.computeIfAbsent(point, ignored -> new Cell());
            switch (thing.type()) {
                case "obstacle" -> cell.obstacle = true;
                case "block", "entity" -> {
                    if (!thing.position().equals(Point.ZERO) && !thing.position().equals(carriedBlock)) {
                        cell.occupied = true;
                    }
                }
                case "marker" -> cell.marked = true;
                case "dispenser" -> cell.dispenser = thing.details();
                default -> { }
            }
        }
        observation.roleZones.forEach(p -> cells.get(position.add(p)).role = true);
        observation.goalZones.forEach(p -> cells.get(position.add(p)).goal = true);
        visited.add(position);
    }

    Set<Point> roles() { return matching(c -> c.role); }
    Set<Point> goals() { return matching(c -> c.goal); }
    Set<Point> dispensers(String type) { return matching(c -> type.equals(c.dispenser)); }

    private Set<Point> matching(java.util.function.Predicate<Cell> predicate) {
        Set<Point> result = new HashSet<>();
        cells.forEach((p, c) -> { if (predicate.test(c)) result.add(p); });
        return result;
    }

    boolean marked(Point position, Point block) {
        return marked(position) || block != null && marked(position.add(block));
    }

    private boolean marked(Point point) {
        Cell cell = cells.get(point);
        return cell != null && cell.marked;
    }

    boolean fits(Point position, Point block, boolean allowMarkers) {
        return free(position, allowMarkers) && (block == null || free(position.add(block), allowMarkers));
    }

    private boolean free(Point point, boolean allowMarkers) {
        Cell cell = cells.get(point);
        return cell != null && !cell.obstacle && !cell.occupied && (allowMarkers || !cell.marked);
    }

    boolean obstacle(Point point) {
        Cell cell = cells.get(point);
        return cell != null && cell.obstacle;
    }

    Route explore(Point position, Point block, Direction heading, long deadline) {
        Comparator<Point> preference = Comparator.comparingInt((Point p) -> position.distance(p))
                .thenComparingInt(p -> -(p.x - position.x) * heading.offset.x
                        - (p.y - position.y) * heading.offset.y)
                .thenComparingInt(Point::x).thenComparingInt(Point::y);
        Set<Point> targets = new LinkedHashSet<>();
        cells.keySet().stream().filter(p -> !visited.contains(p) && fits(p, block, false))
                .sorted(preference).limit(EXPLORATION_TARGETS).forEach(targets::add);
        return route(position, block, targets, null, false, deadline);
    }

    Route escape(Point position, Point block, long deadline) {
        Set<Point> targets = new HashSet<>();
        cells.keySet().stream().filter(p -> fits(p, block, false)).forEach(targets::add);
        // A zero heuristic avoids comparing every search node with every safe cell.
        return search(position, block, targets, null, true, true, deadline);
    }

    Route route(Point start, Point block, Set<Point> targets, Point requiredBlock,
                boolean allowMarkers, long deadline) {
        return search(start, block, targets, requiredBlock, allowMarkers, false, deadline);
    }

    /** A* includes quarter-turns so a carried block can fit around corners. */
    private Route search(Point start, Point block, Set<Point> targets, Point requiredBlock,
                         boolean allowMarkers, boolean escaping, long deadline) {
        if (targets.isEmpty() || System.nanoTime() >= deadline) return null;
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt(Node::estimate)
                .thenComparingLong(Node::order));
        Map<Pose, Integer> costs = new HashMap<>();
        Pose initial = new Pose(start, block);
        long order = 0;
        costs.put(initial, 0);
        open.add(new Node(initial, 0, heuristic(start, targets, escaping), null, order++));
        int expanded = 0;
        while (!open.isEmpty() && expanded++ < MAX_SEARCH_NODES && System.nanoTime() < deadline) {
            Node current = open.remove();
            if (current.cost != costs.get(current.pose)) continue;
            Pose pose = current.pose;
            if (targets.contains(pose.position) && (requiredBlock == null || requiredBlock.equals(pose.block))
                    && (!escaping || !marked(pose.position, pose.block))) {
                return new Route(current.firstAction, current.cost);
            }
            for (int i = 0; i < Direction.values().length; i++) {
                Direction direction = Direction.values()[(heading.ordinal() + i) % Direction.values().length];
                Point next = pose.position.add(direction.offset);
                if (fits(next, pose.block, allowMarkers)) {
                    offer(open, costs, current, new Pose(next, pose.block), direction.move(),
                            targets, escaping, order++);
                }
            }
            if (pose.block != null) {
                for (boolean clockwise : new boolean[]{true, false}) {
                    Point rotated = pose.block.rotate(clockwise);
                    if (fits(pose.position, rotated, allowMarkers)) {
                        offer(open, costs, current, new Pose(pose.position, rotated),
                                new Action("rotate", new Identifier(clockwise ? "cw" : "ccw")),
                                targets, escaping, order++);
                    }
                }
            }
        }
        return null;
    }

    private static void offer(PriorityQueue<Node> open, Map<Pose, Integer> costs, Node previous,
                              Pose next, Action action, Set<Point> targets, boolean escaping, long order) {
        int cost = previous.cost + 1;
        if (cost >= costs.getOrDefault(next, Integer.MAX_VALUE)) return;
        costs.put(next, cost);
        open.add(new Node(next, cost, cost + heuristic(next.position, targets, escaping),
                previous.firstAction == null ? action : previous.firstAction, order));
    }

    private static int heuristic(Point point, Set<Point> targets, boolean escaping) {
        if (escaping) return 0;
        int distance = Integer.MAX_VALUE;
        for (Point target : targets) distance = Math.min(distance, point.distance(target));
        return distance;
    }
}
