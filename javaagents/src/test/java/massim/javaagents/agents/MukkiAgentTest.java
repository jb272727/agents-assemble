package massim.javaagents.agents;

import eis.iilang.*;
import massim.javaagents.MailService;

import java.util.*;

import static massim.javaagents.agents.LocalMap.*;

/** Dependency-free regression checks; run after Maven compiles test sources. */
public final class MukkiAgentTest {
    public static void main(String[] args) {
        headingsAndWorkerPolicy();
        adoptionAndRequestIds();
        confirmedMovementAndLifecycle();
        mapRefreshAndPathfinding();
        carriedFootprintAndRotation();
        hazardsAndDeactivation();
        oneBlockDelivery();
        soloDeliveryTravels();
        cancelledSoloDeliveryReusesBlock();
        System.out.println("MukkiAgent strategy checks passed.");
    }

    private static void headingsAndWorkerPolicy() {
        String[] directions = {"n", "e", "s", "w"};
        for (int i = 0; i < directions.length; i++) {
            Harness h = new Harness("Mukki" + (i + 1));
            Action action = h.turn(0, 0, "worker", "", "", List.of());
            expect(action, "move", directions[i]);
        }
        // The competition profile names all ten workers MG1 through MG10.
        // A historical local name must not silently enable an explorer experiment.
        for (String name : List.of("MG1", "MG2", "MG3", "MG4", "MG5", "MG6", "MG7", "MG8", "MG9", "MG10", "Mukki9")) {
            Harness h = new Harness(name);
            expect(h.turn(0, 0, "default", "", "", List.of(), zone("roleZone", 0, 0)), "adopt", "worker");
        }
    }

    private static void adoptionAndRequestIds() {
        Harness h = new Harness("Mukki1");
        expect(h.turn(10, 0, "default", "", "", List.of(), zone("roleZone", 0, 0)), "adopt", "worker");
        check(h.agent.step() == null, "A request must only receive one action");
        expect(h.turn(11, 1, "default", "adopt", "failed_random", List.of("worker"),
                zone("roleZone", 0, 0)), "adopt", "worker");
        expect(h.turn(12, 2, "worker", "adopt", "success", List.of("worker")), "move", "n");
        check(h.agent.step() == null, "Persistent simStart must not reset action tracking");
    }

    private static void confirmedMovementAndLifecycle() {
        Harness h = new Harness("Mukki2");
        expect(h.turn(50, 0, "default", "", "", List.of(), zone("roleZone", 2, 0)), "move", "e");
        expect(h.turn(51, 1, "default", "move", "failed_random", List.of("e"),
                zone("roleZone", 2, 0)), "move", "e");
        expect(h.turn(52, 2, "default", "move", "success", List.of("e"),
                zone("roleZone", 1, 0)), "move", "e");
        expect(h.turn(53, 3, "default", "move", "success", List.of("e"),
                zone("roleZone", 0, 0)), "adopt", "worker");
        // A reconnect/start snapshot at a later step preserves the existing world.
        expect(h.turn(54, 4, "default", "adopt", "failed_random", List.of("worker"),
                zone("roleZone", 0, 0)), "adopt", "worker");
        h.replace(List.of(new Percept("simEnd"), new Percept("score", new Numeral(0))));
        check(h.agent.step() == null, "Do not act after simulation end");
        expect(h.turn(0, 0, "worker", "", "", List.of()), "move", "e");
        check(h.agent.step() == null, "A new simulation also deduplicates requests");
        // Confirm the old role-zone map was discarded: a fresh default agent should explore.
        expect(h.turn(1, 1, "default", "move", "success", List.of("e")), "move", "e");
    }

    private static void mapRefreshAndPathfinding() {
        LocalMap map = new LocalMap();
        map.observe(observation(thing(1, 0, "obstacle", "")), Point.ZERO, null);
        Route detour = map.route(Point.ZERO, null, Set.of(new Point(2, 0)), null, false, deadline());
        check(detour != null && detour.distance() == 4, "A* must find the shortest detour around an obstacle");
        check(!detour.firstAction().toProlog().equals("move(e)"), "Do not step into an obstacle");
        map.observe(observation(), Point.ZERO, null);
        Route direct = map.route(Point.ZERO, null, Set.of(new Point(2, 0)), null, false, deadline());
        check(direct != null && direct.distance() == 2, "Visible cells must discard vanished obstacles");
        map.observe(observation(thing(1, 0, "entity", "OtherTeam")), Point.ZERO, null);
        check(!map.fits(new Point(1, 0), null, false), "Occupants must block navigation without combat logic");
        check(map.route(Point.ZERO, null, Set.of(new Point(1000, 1000)), null, false, deadline()) == null,
                "Search must stop at the known map and node bound");
        check(map.route(Point.ZERO, null, Set.of(new Point(2, 0)), null, false, 0) == null,
                "An exhausted planning budget must stop search immediately");
    }

    private static void carriedFootprintAndRotation() {
        LocalMap map = new LocalMap();
        Point east = new Point(1, 0);
        Point south = new Point(0, 1);
        map.observe(observation(thing(1, 0, "block", "b0"), thing(1, -1, "obstacle", "")), Point.ZERO, east);
        check(!map.fits(new Point(0, -1), east, false), "The block's destination must also fit");
        Route rotate = map.route(Point.ZERO, east, Set.of(Point.ZERO), south, false, deadline());
        check(rotate != null && rotate.distance() == 1, "A* must include the required final orientation");
        expect(rotate.firstAction(), "rotate", "cw");
        map.observe(observation(thing(1, 0, "block", "b0"), thing(0, 1, "obstacle", "")), Point.ZERO, east);
        Route around = map.route(Point.ZERO, east, Set.of(Point.ZERO), south, false, deadline());
        check(around == null, "A rotation may not finish inside an obstacle");
    }

    private static void hazardsAndDeactivation() {
        Harness h = new Harness("Mukki1");
        Action escape = h.turn(0, 0, "default", "", "", List.of(), zone("roleZone", 0, 0),
                thing(0, 0, "marker", "ci"), thing(0, -1, "marker", "ci"),
                thing(1, 0, "marker", "ci"), thing(0, 1, "marker", "ci"), thing(-1, 0, "marker", "ci"));
        check(escape.getName().equals("move"), "Escape through marked cells when the safe perimeter is multiple steps away");
        expect(h.turn(1, 1, "default", "move", "failed_status", List.of("n"),
                new Percept("deactivated", new Identifier("true"))), "skip");

        LocalMap map = new LocalMap();
        Point east = new Point(1, 0);
        map.observe(observation(thing(1, 0, "block", "b0"), thing(1, 0, "marker", "ci")), Point.ZERO, east);
        check(map.marked(Point.ZERO, east), "A hazard under the carried block also requires escape");
        Route route = map.escape(Point.ZERO, east, deadline());
        check(route != null && route.firstAction() != null, "Find an escape for the entire footprint");

        Harness trapped = new Harness("Mukki1");
        expect(trapped.turn(0, 0, "worker", "", "", List.of(),
                new Percept("energy", new Numeral(5)), thing(0, -1, "obstacle", ""),
                thing(1, 0, "obstacle", ""), thing(0, 1, "obstacle", ""), thing(-1, 0, "obstacle", "")), "skip");
    }

    private static void oneBlockDelivery() {
        Harness h = new Harness("WorkerTest");
        Percept task = task("task0", 0, 1);
        Percept dispenser = thing(1, 0, "dispenser", "b0");
        Percept goal = zone("goalZone", 0, 0);
        expect(h.turn(0, 0, "worker", "", "", List.of(), task, dispenser, goal), "request", "e");
        // Even a reported success is insufficient until the requested block is visible.
        expect(h.turn(1, 1, "worker", "request", "success", List.of("e"), task, dispenser, goal), "request", "e");
        Percept blockEast = thing(1, 0, "block", "b0");
        expect(h.turn(2, 2, "worker", "request", "success", List.of("e"), task, dispenser, goal, blockEast), "attach", "e");
        expect(h.turn(3, 3, "worker", "attach", "failed_random", List.of("e"),
                task, dispenser, goal, blockEast), "attach", "e");
        expect(h.turn(4, 4, "worker", "attach", "success", List.of("e"),
                task, dispenser, goal, blockEast, zone("attached", 1, 0)), "rotate", "cw");
        expect(h.turn(5, 5, "worker", "rotate", "failed_random", List.of("cw"),
                task, dispenser, goal, blockEast, zone("attached", 1, 0)), "rotate", "cw");
        Percept blockSouth = thing(0, 1, "block", "b0");
        expect(h.turn(6, 6, "worker", "rotate", "success", List.of("cw"),
                task, dispenser, goal, blockSouth, zone("attached", 0, 1)), "submit", "task0");
        expect(h.turn(7, 7, "worker", "submit", "failed_random", List.of("task0"),
                task, dispenser, goal, blockSouth, zone("attached", 0, 1)), "submit", "task0");
        expect(h.turn(8, 8, "worker", "submit", "success", List.of("task0"),
                task, dispenser, goal), "request", "e");
    }

    private static void soloDeliveryTravels() {
        Harness h = new Harness("Mukki1");
        Percept task = task("task0", 1, 0);
        Percept block = thing(1, 0, "block", "b0");
        Percept attached = zone("attached", 1, 0);
        // A worker must move with an attached block and confirm each server result.
        expect(h.turn(0, 0, "worker", "", "", List.of(), task,
                thing(1, 0, "dispenser", "b0"), zone("goalZone", 0, 2)), "request", "e");
        expect(h.turn(1, 1, "worker", "request", "success", List.of("e"), task, block,
                thing(1, 0, "dispenser", "b0"), zone("goalZone", 0, 2)), "attach", "e");
        expect(h.turn(2, 2, "worker", "attach", "success", List.of("e"), task, block, attached,
                thing(1, 0, "dispenser", "b0"), zone("goalZone", 0, 2)), "move", "s");
        expect(h.turn(3, 3, "worker", "move", "success", List.of("s"), task, block, attached,
                thing(1, -1, "dispenser", "b0"), zone("goalZone", 0, 1)), "move", "s");
        expect(h.turn(4, 4, "worker", "move", "success", List.of("s"), task, block, attached,
                thing(1, -2, "dispenser", "b0"), zone("goalZone", 0, 0)), "submit", "task0");
    }

    private static void cancelledSoloDeliveryReusesBlock() {
        Harness h = new Harness("Mukki1");
        Percept old = task("old", 1, 0), replacement = task("replacement", 0, 1);
        Percept dispenser = thing(1, 0, "dispenser", "b0"), block = thing(1, 0, "block", "b0");
        Percept goal = zone("goalZone", 0, 0), attached = zone("attached", 1, 0);
        expect(h.turn(0, 0, "worker", "", "", List.of(), old, dispenser, goal), "request", "e");
        expect(h.turn(1, 1, "worker", "request", "success", List.of("e"), old, dispenser, block, goal), "attach", "e");
        expect(h.turn(2, 2, "worker", "attach", "success", List.of("e"), replacement, dispenser, block, goal, attached), "rotate", "cw");
        expect(h.turn(3, 3, "worker", "rotate", "failed_random", List.of("cw"), replacement, dispenser, block, goal, attached), "rotate", "cw");
        expect(h.turn(4, 4, "worker", "rotate", "success", List.of("cw"), replacement, dispenser,
                thing(0, 1, "block", "b0"), goal, zone("attached", 0, 1)), "submit", "replacement");
    }

    private static Observation observation(Percept... extra) {
        List<Percept> percepts = new ArrayList<>(List.of(role("worker"), new Percept("role", new Identifier("worker"))));
        percepts.addAll(List.of(extra));
        return new Observation(percepts);
    }

    private static Percept role(String name) {
        List<Parameter> actions = new ArrayList<>();
        for (String action : List.of("move", "skip", "rotate", "adopt", "detach", "clear")) actions.add(new Identifier(action));
        if (!name.equals("default")) {
            actions.add(new Identifier("attach"));
            actions.add(new Identifier("request"));
            actions.add(new Identifier("submit"));
        }
        ParameterList speed = name.equals("worker")
                ? new ParameterList(new Numeral(2), new Numeral(1), new Numeral(1), new Numeral(0))
                : new ParameterList(new Numeral(1));
        return new Percept("role", new Identifier(name), new Numeral(5),
                new ParameterList(actions), speed, new Numeral(0.3), new Numeral(1));
    }

    private static Percept zone(String name, int x, int y) { return new Percept(name, new Numeral(x), new Numeral(y)); }
    private static Percept thing(int x, int y, String type, String details) {
        return new Percept("thing", new Numeral(x), new Numeral(y), new Identifier(type), new Identifier(details));
    }
    private static Percept task(String name, int x, int y) {
        return new Percept("task", new Identifier(name), new Numeral(100), new Numeral(10),
                new ParameterList(new Function("req", new Numeral(x), new Numeral(y), new Identifier("b0"))));
    }
    private static long deadline() { return System.nanoTime() + 1_000_000_000L; }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static void expect(Action actual, String name, String... parameters) {
        check(actual != null && actual.getName().equals(name)
                        && actual.getParameters().stream().map(Observation::value).toList().equals(List.of(parameters)),
                "Expected " + name + Arrays.toString(parameters) + " but got " + actual);
    }

    private static final class Harness {
        final MukkiAgent agent;
        List<Percept> previous = List.of();
        Harness(String name) { this(new MukkiAgent(name, new MailService())); }
        Harness(MukkiAgent agent) { this.agent = agent; }
        void replace(List<Percept> current) {
            agent.setPercepts(current, previous);
            previous = current;
        }
        Action turn(long id, int step, String role, String lastAction, String result, List<String> params, Percept... extra) {
            List<Percept> current = new ArrayList<>(List.of(new Percept("simStart"),
                    MukkiAgentTest.role("default"), MukkiAgentTest.role("worker"),
                    new Percept("actionID", new Numeral(id)), new Percept("step", new Numeral(step)),
                    new Percept("role", new Identifier(role)), new Percept("score", new Numeral(0)),
                    new Percept("energy", new Numeral(100)), new Percept("deactivated", new Identifier("false")),
                    new Percept("lastAction", new Identifier(lastAction)), new Percept("lastActionResult", new Identifier(result)),
                    new Percept("lastActionParams", new ParameterList(params.stream().<Parameter>map(Identifier::new).toList()))));
            // Replace scalar defaults when a test overrides one.
            for (Percept percept : extra) {
                if (Set.of("energy", "deactivated").contains(percept.getName())) current.removeIf(p -> p.getName().equals(percept.getName()));
                current.add(percept);
            }
            replace(current);
            return agent.step();
        }
    }
}
