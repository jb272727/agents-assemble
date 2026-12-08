package massim.javaagents.agents;

import eis.iilang.*;
import massim.javaagents.MailService;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Benchmark-only solo scorer: abandon repeatedly blocked sources for 40 turns.
 * Shares only verified friendly maps. This is a separate solo strategy, not an
 * upgraded MukkiAgent: multi-block assembly is tested by Mukki and MMD instead.
 */
final class AdaptiveScorer extends Agent {
    private record Job(Observation.Task task, Point dispenser, Point pickup, int cost) {}
    private final LocalMap map = new LocalMap();
    private final Map<Point, Integer> unavailable = new HashMap<>();
    private final Direction heading;
    private Point position = Point.ZERO, block;
    private Job job;
    private Action previous;
    private Observation prepared;
    private long lastId = -1, deadline;
    private int failures;
    int sourceSwitches;

    AdaptiveScorer(String name, MailService mail) {
        super(name, mail);
        int index = Integer.parseInt(name.replaceAll("\\D", "")) - 1;
        heading = Direction.values()[Math.floorMod(index, 4)];
        map.setHeading(heading);
    }

    @Override public void handlePercept(Percept percept) {}
    @Override public void handleMessage(Percept message, String sender) {}

    @Override public void prepareStep() {
        Observation o = new Observation(getPercepts());
        if (o.actionId <= lastId) return;
        if (lastId < 0) beginMapSimulation();
        if (previous != null && previous.getName().equals(o.lastAction)) {
            boolean success = o.lastResult.equals("success");
            if (success) {
                switch (o.lastAction) {
                    case "move" -> position = position.add(direction(o.lastParams.get(0)).offset);
                    case "attach" -> block = direction(o.lastParams.get(0)).offset;
                    case "rotate" -> { if (block != null) block = block.rotate(o.lastParams.get(0).equals("cw")); }
                    case "detach" -> block = null;
                    case "submit" -> { block = null; job = null; }
                    default -> { }
                }
                failures = 0;
            } else if (!o.lastResult.equals("failed_random") && job != null && block == null
                    && Set.of("request", "attach", "move").contains(o.lastAction)) failures++;
        }
        if (block != null && (!o.attached.contains(block) || !o.blockAt(block))) block = null;
        if (o.deactivated) { block = null; job = null; }
        map.observeFootprint(o, position, block == null ? Set.of() : Set.of(block));
        shareMap(o, map, position, block == null ? Set.of() : Set.of(block));
        if (failures >= 3 && job != null && block == null) {
            unavailable.put(map.topology().key(job.dispenser), o.step + 40);
            sourceSwitches++;
            failures = 0;
            job = null;
        }
        unavailable.entrySet().removeIf(e -> e.getValue() <= o.step);
        lastId = o.actionId;
        prepared = o;
    }

    @Override public Action step() {
        prepareStep();
        if (prepared == null) throw new IllegalStateException("Missing adaptive observation");
        Observation o = prepared;
        prepared = null;
        deadline = LocalMap.planningDeadline(35_000_000);
        previous = choose(o);
        return previous;
    }

    private Action choose(Observation o) {
        if (o.deactivated) return new Action("skip");
        if (map.marked(position, block)) return follow(map.escape(position, block, deadline), o);
        if (!o.role.equals("worker")) {
            if (o.roleZones.contains(Point.ZERO)) return action("adopt", "worker");
            return follow(map.route(position, block, map.roles(), null, false, deadline), o);
        }
        if (job != null && !o.tasks.contains(job.task)) job = null;
        if (job == null && block != null) return action("detach", Direction.toward(block).name);
        if (job == null) job = select(o);
        if (job == null) return explore(o);
        if (block == null) {
            // An occupied source can stay apparently successful at request time.
            // Count visible ownership as blockage as well as failed actions.
            Point offset = map.relative(position, job.dispenser);
            if (o.things.stream().anyMatch(t -> t.position().equals(offset)
                    && t.type().equals("entity"))) {
                unavailable.put(map.topology().key(job.dispenser), o.step + 40);
                sourceSwitches++;
                job = null;
                return explore(o);
            }
            if (!map.sameTile(position, job.pickup)) {
                Route route = map.route(position, null, Set.of(job.pickup), null, false, deadline);
                if (route == null) {
                    unavailable.put(map.topology().key(job.dispenser), o.step + 40);
                    sourceSwitches++;
                    job = null;
                }
                return follow(route, o);
            }
            String side = Direction.toward(offset).name;
            return action(o.blockAt(offset, job.task.blockType()) ? "attach" : "request", side);
        }
        if (o.goalZones.contains(Point.ZERO) && block.equals(job.task.offset())) return action("submit", job.task.name());
        return follow(map.route(position, block, map.goals(), job.task.offset(), false, deadline), o);
    }

    private Job select(Observation o) {
        if (map.goals().isEmpty()) return null;
        List<Job> candidates = new ArrayList<>();
        for (Observation.Task task : o.tasks) {
            if (!task.solo() || task.deadline() <= o.step) continue;
            for (Point dispenser : map.dispensers(task.blockType())) {
                if (unavailable.containsKey(map.topology().key(dispenser))) continue;
                for (Direction d : Direction.values()) {
                    Point pickup = dispenser.subtract(d.offset);
                    if (!map.fits(pickup, null, false)) continue;
                    int cost = map.distance(position, pickup) + map.goals().stream()
                            .mapToInt(g -> map.distance(pickup, g)).min().orElse(0) + 3;
                    if (o.step + cost <= task.deadline()) candidates.add(new Job(task, dispenser, pickup, cost));
                }
            }
        }
        candidates.sort(Comparator.comparingInt(Job::cost).thenComparing(j -> j.task.name())
                .thenComparingInt(j -> j.pickup.x()).thenComparingInt(j -> j.pickup.y()));
        for (Job candidate : candidates) {
            if (System.nanoTime() >= deadline) break;
            if (map.route(position, null, Set.of(candidate.pickup), null, false, deadline) != null) return candidate;
        }
        return null;
    }

    private Action follow(Route route, Observation o) {
        return route != null && route.firstAction() != null ? route.firstAction() : explore(o);
    }

    private Action explore(Observation o) {
        Route route = map.explore(position, block, heading, deadline);
        if (route != null && route.firstAction() != null) return route.firstAction();
        for (Direction d : Direction.values()) {
            if (map.fits(position.add(d.offset), block, false)) return d.move();
            if (o.can("clear") && o.energy > 10 && map.obstacle(position.add(d.offset)))
                return new Action("clear", new Numeral(d.offset.x()), new Numeral(d.offset.y()));
        }
        return new Action("skip");
    }

    private static Direction direction(String name) {
        return Arrays.stream(Direction.values()).filter(d -> d.name.equals(name)).findFirst().orElseThrow();
    }
    private static Action action(String name, String parameter) { return new Action(name, new Identifier(parameter)); }
}
