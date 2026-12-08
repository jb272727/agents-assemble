package massim.javaagents.agents;

import eis.iilang.*;
import massim.eismassim.entities.ScenarioEntity;
import massim.javaagents.MailService;
import massim.protocol.data.Position;
import massim.protocol.messages.*;
import massim.protocol.messages.scenario.StepPercept;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;
import static massim.javaagents.agents.TurtleAgentTest.call;
import static massim.javaagents.agents.MapTeamTest.check;

/** Real-engine regressions for bank latency, safe ownership, refill, and assembly collection. */
public final class TurtleBankEngineTest {
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        List<String> results = new ArrayList<>();
        try {
            if (!Boolean.getBoolean("bank.tests.verbose")) System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            for (boolean reverse : new boolean[]{false, true}) {
                Fixture bare = new Fixture(false, reverse, false); bare.startTask(false); bare.untilSubmitted();
                Fixture bank = new Fixture(true, reverse, false); bank.startTask(false); bank.untilSubmitted();
                check(bank.firstAttach <= bare.firstAttach, "Ready bank must not delay collection: " + bank.trace);
                check(bank.donations > 0, "Worker must use a turtle donation");
                for (int i = 0; i < 20; i++) bank.tick();
                check(bank.shell() == 3, "Turtle must replenish after collection");
                Fixture failed = new Fixture(true, reverse, true); failed.startTask(false); failed.untilSubmitted();
                check(!failed.failDetach, "Injected failed detach must be exercised");
                Fixture assembly = new Fixture(true, reverse, true, 3); assembly.startTask(true); assembly.untilSubmitted();
                check(assembly.donations > 0, "Assembly must collect from the bank");
                Fixture competing = new Fixture(true, reverse, false, 3); competing.startTask(false);
                competing.untilSubmitted();
                call(competing.state, "createTask", "bank-task-2", 250, 1, Map.of(Position.of(-1, 0), "b0"));
                for (int i = 0; i < 80 && competing.donations < 2; i++) competing.tick();
                check(competing.donations >= 2, "A second willing worker must receive a replenished donation");
                queuedCustomersBeforeRefill(reverse);
                Fixture cancelled = new Fixture(true, reverse, false); cancelled.startTask(false);
                for (int i = 0; i < 8 && cancelled.shell() == 3; i++) cancelled.tick();
                call(cancelled.state, "createTask", "bank-task", -1, 1, Map.of(Position.of(-1, 0), "b0"));
                for (int i = 0; i < 15; i++) cancelled.tick();
                check(cancelled.shell() == 3, "Cancelled collection must return the donation to the shell");
                Fixture vanished = new Fixture(true, reverse, false); vanished.startTask(false);
                for (int i = 0; i < 8 && vanished.shell() == 3; i++) vanished.tick();
                Object gift = call(vanished.grid, "getUniqueAttachable", Position.of(12, 10));
                check(gift != null, "A physical bank donation must exist before injecting its loss");
                call(gift, "destroy");
                vanished.untilSubmitted(); // A completed refill authorizes a new request, never a shared attachment.
                results.add("planningOrder=" + (reverse ? "reversed" : "normal") + " barePickupTurns=" + bare.firstAttach
                        + " bankPickupTurns=" + bank.firstAttach + " bankDonations=" + bank.donations
                        + " assemblyDonations=" + assembly.donations);
            }
            check(TurtleTeam.band(3).cap() == 5 && TurtleTeam.band(4).cap() == 3
                    && TurtleTeam.band(8).dedicated() == 1 && TurtleTeam.band(12).cap() == 2, "Accepted per-type staffing bands");
            dynamicAndHelp();
            preservesScoringWhenPromotionIsDeclined();
            respectsSupplyGate();
            protectsFriendlySourceIntent();
            retiringBankUsesItsStock();
            liveFormationAndBudgetReduction();
        } finally { System.setOut(output); }
        results.forEach(System.out::println);
        System.out.println("Real-engine turtle bank checks passed: collection latency, failed detachment, ownership, refill, and assembly.");
    }

    private static void queuedCustomersBeforeRefill(boolean reverse) throws Exception {
        Fixture f = new Fixture(true, reverse, false, 3, true, true);
        int start = f.trace.size();
        f.startTask(false);
        for (int i = 0; i < 50 && f.donations < 2; i++) f.tick();
        check(f.donations >= 2, "Both workers must collect bank donations: " + f.trace.subList(start, f.trace.size()));
        check(f.trace.subList(start, f.trace.size()).stream().noneMatch(a -> a.contains("/0:request(")),
                "Waiting customers must receive existing stock before the first refill: " + f.trace.subList(start, f.trace.size()));
        for (int i = 0; i < 30 && f.shell() < 3; i++) f.tick();
        check(f.shell() == 3, "Replenish both donated shell blocks after serving the queued workers");
    }

    private static void liveFormationAndBudgetReduction() throws Exception {
        Fixture f = new Fixture(false, false, false, 10, false);
        JSONObject settings = new JSONObject(Files.readString(Path.of("javaagents/conf/MukkiAgents/javaagentsconfig.json")))
                .getJSONObject("turtle-policy");
        f.mail.turtles().configurePolicy(settings); f.mail.turtles().configureDispenserUpperBound(0);
        MukkiAgent worker = (MukkiAgent) f.agents.get(1); worker.dynamicTurtles(true);
        for (int i = 0; i < f.agents.size(); i++) if (i != 1) f.paused.add(i);
        Object hub = call(f.grid, "entities");
        call(f.entities.get(1), "setRole", call(hub, "getRole", "constructor"));
        call(call(f.grid, "dispensers"), "create", Position.of(25, 10), "b0");
        Object enemy = call(hub, "create", Position.of(9, 10), "LiveEnemy", "Enemy", call(hub, "getRole", "worker"));
        Map<Position, String> shape = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) shape.put(Position.of(-1, i), "b0");
        call(f.state, "createTask", "live-demand", 450, 1, shape);
        for (int i = 0; i < 4; i++) f.tick(); // All participants publish while the candidate waits for traffic evidence.
        check(worker.mapTeamMembers().size() >= 9, "Live formation needs a complete aligned group with eight reserved scorers");
        f.running = true;
        for (int i = 0; i < 30 && (!worker.isTurtling()
                || ((Set<?>) call(f.entities.get(1), "getAttachments")).size() != 3
                || !f.position(1).equals(Position.of(11, 10))); i++) f.tick();
        check(worker.isTurtling() && ((Set<?>) call(f.entities.get(1), "getAttachments")).size() == 3
                && f.position(1).equals(Position.of(11, 10)), "Live policy must actually form a bank with unknown total supply and a known fallback");
        Position center = f.position(1);
        Set<Point> shell = new HashSet<>();
        for (Object block : (Set<?>) call(f.entities.get(1), "getAttachments")) {
            Position p = (Position) call(block, "getPosition"); shell.add(new Point(p.x - center.x, p.y - center.y));
        }
        Direction gap = Arrays.stream(Direction.values()).filter(d -> !shell.contains(d.offset)).findFirst().orElseThrow();
        call(f.grid, "moveWithoutAttachments", enemy, Position.of(center.x + 2 * gap.offset.x(), center.y + 2 * gap.offset.y()));
        boolean rotated = false;
        for (int i = 0; i < 3; i++) {
            f.tick();
            rotated |= call(f.entities.get(1), "getLastAction").equals("rotate")
                    && call(f.entities.get(1), "getLastActionResult").equals("success");
        }
        check(rotated, "Force a confirmed enemy-driven rotation before reducing the budget");
        call(f.grid, "moveWithoutAttachments", enemy, Position.of(28, 28));
        f.mail.turtles().dynamicCap(0);
        for (int i = 0; i < 4; i++) { f.tick(); check(worker.isTurtling(), "Budget reduction must preserve the ten-turn engagement hold"); }
        for (int i = 0; i < 50 && worker.isTurtling(); i++) f.tick();
        check(!worker.isTurtling() && worker.turtleEvents().stream()
                .anyMatch(e -> e.event().equals("release") && e.reason().equals("reserve scorers")),
                "A quiet bank must release after engagement expires when its live budget is reduced");
    }

    private static void retiringBankUsesItsStock() throws Exception {
        Fixture f = new Fixture(false, false, false);
        f.mail.turtles().configurePolicy(new JSONObject().put("reuse-bank-stock", true)
                .put("prioritize-scoring", true).put("activity-based-release", true)
                .put("idle-turns", 100).put("max-setup-turns", 40));
        MukkiAgent worker = (MukkiAgent) f.agents.get(1); worker.dynamicTurtles(true);
        Object zone = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
        call(f.grid, "addZone", zone, Position.of(15, 10), 1);
        Object hub = call(f.grid, "entities");
        Object enemy = call(hub, "create", Position.of(9, 10), "BankEnemy", "Enemy", call(hub, "getRole", "worker"));
        f.running = true;
        for (int i = 0; i < 65 && (!worker.isTurtling()
                || ((Set<?>) call(f.entities.get(1), "getAttachments")).size() != 3
                || !f.position(1).equals(Position.of(11, 10))); i++) f.tick();
        check(worker.isTurtling() && ((Set<?>) call(f.entities.get(1), "getAttachments")).size() == 3,
                "Stock reuse fixture must establish a three-block dynamic bank");
        call(f.grid, "moveWithoutAttachments", enemy, Position.of(28, 28));
        int beforeDemand = f.trace.size();
        f.startTask(false); f.untilSubmitted();
        check(worker.turtleEvents().stream().anyMatch(e -> e.event().equals("scoring") && e.reason().startsWith("retained bank block")),
                "Retirement must keep a useful bank block for its own scoring job");
        check(f.trace.subList(beforeDemand, f.trace.size()).stream()
                .noneMatch(a -> a.contains("/1:request(") || a.contains("/1:attach(")),
                "A stocked returning scorer must submit without dispensing or attaching another block");
    }

    private static void protectsFriendlySourceIntent() throws Exception {
        Fixture f = new Fixture(false, false, false);
        f.mail.turtles().configurePolicy(new JSONObject().put("prioritize-scoring", true));
        Agent collector = f.agents.get(0), candidate = f.agents.get(1);
        LocalMap local = new LocalMap();
        Observation o = new Observation(candidate.getPercepts());
        local.observeFootprint(o, Point.ZERO, Set.of());
        Point source = new Point(-4, 0); // Candidate began at x=15; the dispenser is x=11.
        f.mail.turtles().collecting(collector, new Point(1, 0)); // Collector began at x=10.
        check(!f.mail.turtles().claim(candidate, local, source, "b0", o.step, true),
                "Fresh aligned collection intent must prevent occupying the friendly's source");
        f.tick(); f.tick();
        o = new Observation(candidate.getPercepts());
        check(f.mail.turtles().claim(candidate, local, source, "b0", o.step, true),
                "An expired collection intent must not block a source indefinitely");
    }

    private static void respectsSupplyGate() throws Exception {
        Fixture f = new Fixture(false, false, false, 3);
        f.mail.turtles().configureDispenserUpperBound(3);
        f.mail.turtles().configurePolicy(new JSONObject().put("max-active", 1).put("min-dispenser-upper-bound", 9).put("prepare-constructor", true));
        f.mail.turtles().dynamicCap(4);
        MukkiAgent worker = (MukkiAgent) f.agents.get(1); worker.dynamicTurtles(true);
        Object role = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
        call(f.grid, "addZone", role, Position.of(15, 10), 1);
        Object hub = call(f.grid, "entities");
        call(hub, "create", Position.of(9, 10), "NearbyEnemy", "Enemy", call(hub, "getRole", "worker"));
        f.running = true;
        for (int i = 0; i < 12; i++) f.tick();
        check(worker.turtleEvents().isEmpty() && f.mail.turtles().activeCap() == 0,
                "Low supply must disable promotion even with enemy evidence, support, and a requested cap of four");
        f.mail.turtles().configureDispenserUpperBound(12); f.mail.turtles().dynamicCap(-1);
        check(f.mail.turtles().activeCap() == 1, "The configured plentiful band must permit one dynamic turtle");
    }

    private static void preservesScoringWhenPromotionIsDeclined() throws Exception {
        List<List<String>> traces = new ArrayList<>();
        for (int cap : new int[]{0, 4}) {
            Fixture f = new Fixture(false, false, false);
            f.mail.turtles().dynamicCap(cap);
            f.mail.turtles().configurePolicy(new JSONObject().put("prioritize-scoring", true).put("protect-solo-turns", 0));
            ((MukkiAgent) f.agents.get(1)).dynamicTurtles(true);
            Object role = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                    .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
            call(f.grid, "addZone", role, Position.of(15, 10), 1);
            Object hub = call(f.grid, "entities");
            call(hub, "create", Position.of(9, 10), "NearbyEnemy", "Enemy", call(hub, "getRole", "worker"));
            f.tick(); f.tick(); // Observe repeat enemy use before the short scoring task arrives.
            f.startTask(false); f.untilSubmitted();
            MukkiAgent worker = (MukkiAgent) f.agents.get(1);
            check(worker.turtleEvents().isEmpty(), "A feasible short delivery must prevent promotion");
            traces.add(List.copyOf(f.trace));
        }
        check(traces.get(0).equals(traces.get(1)), "Declined admission must leave normal scoring actions unchanged");
    }

    private static void dynamicAndHelp() throws Exception {
        Fixture f = new Fixture(false, false, false, 3);
        MukkiAgent worker = (MukkiAgent) f.agents.get(1); worker.dynamicTurtles(true);
        f.mail.turtles().configureDispenserUpperBound(3);
        Object roleZone = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
        call(f.grid, "addZone", roleZone, Position.of(15, 10), 1);
        Object hub = call(f.grid, "entities");
        Object enemy = call(hub, "create", Position.of(9, 10), "Hostile", "Enemy", call(hub, "getRole", "digger"));
        f.running = true;
        for (int i = 0; i < 10 && !worker.isTurtling(); i++) f.tick();
        check(worker.isTurtling(), "Fresh aligned support plus enemy traffic must allow promotion");
        for (int i = 0; i < 25; i++) f.tick();
        call(f.grid, "moveWithoutAttachments", enemy, Position.of(28, 28));
        for (int i = 0; i < 80 && worker.isTurtling(); i++) f.tick();
        check(!worker.isTurtling(), "An unengaged low-value dynamic turtle must finish handoff/refill and return to scoring");
        f.tick();
        check(new Observation(worker.getPercepts()).role.equals("constructor"),
                "Retired constructor must resume scoring without an unnecessary worker-role trip");

        Fixture quiet = new Fixture(false, false, false, 3);
        MukkiAgent idle = (MukkiAgent) quiet.agents.get(1); idle.dynamicTurtles(true); quiet.running = true;
        call(quiet.grid, "addZone", roleZone, Position.of(15, 10), 1);
        for (int i = 0; i < 10; i++) quiet.tick();
        check(idle.turtleEvents().isEmpty(), "Dispenser discovery and friendly presence alone must not activate a turtle");

        Fixture help = new Fixture(true, false, false, 3);
        call(help.grid, "addZone", roleZone, Position.of(15, 10), 1);
        hub = call(help.grid, "entities");
        enemy = call(hub, "create", Position.of(14, 10), "Attacker", "Enemy", call(hub, "getRole", "digger"));
        help.running = true; help.tick();
        Position target = help.position(0), origin = (Position) call(enemy, "getPosition");
        check(call(help.state, "handleClearAction", enemy, target.relativeTo(origin)).equals("success"), "Actual ranged attack must damage the constructor turtle");
        boolean retaliated = false;
        for (int i = 0; i < 8; i++) {
            help.tick();
            for (int j = 1; j < help.entities.size(); j++) retaliated |= call(help.entities.get(j), "getLastAction").equals("clear")
                    && call(help.entities.get(j), "getLastActionResult").equals("success");
        }
        check(retaliated, "A timely helper must route/adopt digger and attack the confirmed enemy");
    }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("bank-test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage m) { return simStartToIIL(m); }
        Collection<Percept> snapshot(RequestActionMessage m) { return requestActionToIIL(m); }
    }

    private static final class Fixture {
        final MailService mail = new MailService();
        final Bridge bridge = new Bridge();
        final List<Agent> agents = new ArrayList<>();
        final List<Object> entities = new ArrayList<>();
        final List<List<Percept>> initial = new ArrayList<>(), previous = new ArrayList<>();
        final List<String> trace = new ArrayList<>();
        final Set<Integer> paused = new HashSet<>();
        final boolean bank, reverse;
        final Object simulation, state, grid;
        int step, taskStart, submitted, firstAttach = -1, donations;
        boolean failDetach, running;

        Fixture(boolean bank, boolean reverse, boolean failure) throws Exception { this(bank, reverse, failure, 2); }
        Fixture(boolean bank, boolean reverse, boolean failure, int count) throws Exception { this(bank, reverse, failure, count, true); }
        Fixture(boolean bank, boolean reverse, boolean failure, int count, boolean withGoal) throws Exception {
            this(bank, reverse, failure, count, withGoal, false);
        }
        Fixture(boolean bank, boolean reverse, boolean failure, int count, boolean withGoal, boolean nearbyCustomers) throws Exception {
            this.bank = bank; this.reverse = reverse; failDetach = failure;
            Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, 17L);
            JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json"))).getJSONArray("match").getJSONObject(0);
            config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
            config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json")))).getJSONObject("regulation").put("chance", 0);
            config.put("grid", new JSONObject().put("width", 40).put("height", 40).put("instructions", new JSONArray())
                    .put("goals", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]")).put("moveProbability", 0))
                    .put("roleZones", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]"))));
            config.put("dispensers", new JSONArray("[0,0]")).put("entities", new JSONObject().put("standard", count)).put("randomFail", 0);
            config.getJSONObject("tasks").put("concurrent", 0); config.getJSONObject("events").put("chance", 0);
            Object team = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("MG");
            Object rivals = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("Enemy");
            for (int i = 0; i < count; i++) call(team, "addAgent", "engine-" + i, "");
            for (int i = 0; i < count; i++) call(rivals, "addAgent", "rival-" + i, "");
            simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
            Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", 500, config, new LinkedHashSet<>(List.of(team, rivals)));
            state = call(simulation, "getState"); grid = call(state, "grid");
            for (int i = 0; i < count; i++) call(grid, "moveWithoutAttachments", call(call(grid, "entities"), "getByName", "rival-" + i), Position.of(30 + i, 30));
            for (int i = 0; i < count; i++) {
                Agent agent = i == 0 && bank ? new TurtleAntic2("MG1", mail) : new MukkiAgent("MG" + (i + 1), mail);
                if (agent instanceof MukkiAgent w) w.dynamicTurtles(false);
                MapTeamTest.register(mail, agent, "configured-faction"); agents.add(agent);
                Object entity = call(call(grid, "entities"), "getByName", "engine-" + i); entities.add(entity);
                Position[] liveStarts = { Position.of(8,10), Position.of(14,10), Position.of(16,13), Position.of(18,9),
                        Position.of(19,12), Position.of(21,10), Position.of(22,14), Position.of(24,12), Position.of(26,9), Position.of(27,13) };
                call(grid, "moveWithoutAttachments", entity, nearbyCustomers && i > 0
                        ? i == 1 ? Position.of(13, 10) : Position.of(11, 12) : count > 3 ? liveStarts[i]
                        : i == 0 ? Position.of(10, 10) : i == 1 ? Position.of(15, 10) : Position.of(15, 13));
                call(entity, "setRole", call(call(grid, "entities"), "getRole", i == 0 && bank ? "constructor" : "worker"));
                initial.add(bridge.initial((SimStartMessage) starts.get("engine-" + i))); previous.add(List.of());
            }
            call(call(grid, "dispensers"), "create", Position.of(11, 10), "b0");
            Object goal = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                    .filter(e -> ((Enum<?>) e).name().equals("GOAL")).findFirst().orElseThrow();
            if (withGoal) call(grid, "addZone", goal, Position.of(nearbyCustomers ? 17 : 15, 10), 1);
            if (count == 3) call(call(grid, "dispensers"), "create", Position.of(15, 14), "b1");
            for (int i = 0; i < 25 && (!bank || shell() < 3 || !position(0).equals(Position.of(11, 10))); i++) tick();
            check(!bank || shell() == 3, "Bank must form before demand");
        }
        int shell() throws Exception { return ((Set<?>) call(entities.get(0), "getAttachments")).size(); }
        Position position(int i) throws Exception { return (Position) call(entities.get(i), "getPosition"); }
        void startTask(boolean assembly) throws Exception {
            Map<Position, String> shape = new LinkedHashMap<>(); shape.put(Position.of(-1, 0), "b0");
            if (assembly) shape.put(Position.of(-1, 1), "b1");
            call(state, "createTask", "bank-task", 250, 1, shape); taskStart = step; running = true;
        }
        void untilSubmitted() throws Exception {
            for (int i = 0; i < 180 && submitted == 0; i++) tick();
            check(submitted > 0, "Bank fixture failed to submit: " + trace);
        }
        void tick() throws Exception {
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            for (int i = 0; i < agents.size(); i++) {
                RequestActionMessage snapshot = (RequestActionMessage) snapshots.get("engine-" + i);
                snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                List<Percept> p = new ArrayList<>(initial.get(i)); p.add(new Percept("simStart"));
                p.addAll(bridge.snapshot(new StepPercept(snapshot.makeContent())));
                agents.get(i).setPercepts(p, previous.get(i)); previous.set(i, p);
            }
            agents.forEach(Agent::prepareStep);
            Map<String, ActionMessage> actions = new HashMap<>(); ActionMessage failed = null;
            for (int j = 0; j < agents.size(); j++) {
                int i = reverse ? agents.size() - j - 1 : j;
                Action a = i == 0 && !bank || !running && i != 0 || paused.contains(i) ? new Action("skip") : agents.get(i).step();
                trace.add(step + "/" + i + ":" + a.toProlog());
                ActionMessage message = new ActionMessage(bridge.actionToJSON(step, a).getJSONObject("content"));
                if (i == 0 && failDetach && a.getName().equals("detach")) {
                    failed = message; failDetach = false;
                    message = new ActionMessage(bridge.actionToJSON(step, new Action("skip")).getJSONObject("content"));
                }
                actions.put("engine-" + i, message);
            }
            call(simulation, "step", step, actions);
            if (failed != null) { call(entities.get(0), "setNewAction", failed); call(entities.get(0), "setLastActionResult", "failed_random"); }
            for (int i = 1; i < agents.size(); i++) {
                Set<?> attached = (Set<?>) call(entities.get(i), "getAttachments");
                Set<?> currentShell = (Set<?>) call(entities.get(0), "getAttachments");
                check(!bank || currentShell.stream().noneMatch(attached::contains), "Customer must never share a turtle attachment");
                if (call(entities.get(i), "getLastActionResult").equals("success")) {
                    if (call(entities.get(i), "getLastAction").equals("submit")) submitted++;
                    if (call(entities.get(i), "getLastAction").equals("attach")) {
                        if (firstAttach < 0) firstAttach = step - taskStart + 1;
                        // Donation was detached in an earlier snapshot, so use the turtle's reported handoff tile.
                        Agent customer = agents.get(i);
                        if (bank && customer.turtles().banks(customer, step).stream().anyMatch(b -> b.customer().equals(customer.getName()))) donations++;
                    }
                }
            }
            step++;
        }
    }
}
