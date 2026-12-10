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
import static massim.javaagents.agents.MapTeamTest.check;
import static massim.javaagents.agents.TurtleAgentTest.call;

/** Physical multi-agent assembly using real server rules, EIS snapshots, and mailbox discovery. */
public final class AssemblyEngineTest {
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        try {
            if (!Boolean.getBoolean("assembly.tests.verbose")) System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            preservesTaskShapes();
            twoBlockDelivery(false, false);
            twoBlockDelivery(true, true);
            largerShapeWithReusableCourier();
            differentOrientationsAndRepeatedTypes();
            conflictingAndInvalidOffers();
            blockedRendezvousReplans();
            lostRootReleasesTheGraph();
            expirationReleasesAttachments();
            unavailableHelperReleasesBuilder();
            isolatedWorkersKeepSoloScoring();
            wholeTaskAgreementAndParallelCollection();
            replacesHelperWithoutDiscardingRoot();
            hazardEscapePreservesAgreement();
            parallelFeasibleSquads();
            passiveTrafficRepairsDelivery();
            connectedCourierEscapesAfterDetach();
        } finally { System.setOut(output); }
        System.out.println("Real-engine assembly checks passed: whole-task commitment, parallel collection/squads, helper repair, loaded hazard escape, 2-4 blocks, reusable couriers, failures, stale messages, blocked sites, ownership, expiration and solo fallback.");
    }

    private static void preservesTaskShapes() {
        Observation observation = new Observation(List.of(new Percept("task", new Identifier("shape"), new Numeral(60), new Numeral(40),
                new ParameterList(new Function("req", new Numeral(1), new Numeral(2), new Identifier("b2")),
                        new Function("req", new Numeral(0), new Numeral(1), new Identifier("b0")),
                        new Function("req", new Numeral(1), new Numeral(1), new Identifier("b1"))))));
        Observation.Task task = observation.tasks.get(0);
        check(task.requirements().size() == 3 && task.reward() == 40 && task.deadline() == 60 && !task.solo(), "All typed task offsets and metadata must survive parsing");
        check(task.requirements().contains(new Observation.Requirement(new Point(1, 2), "b2")), "Distant blocks must not be discarded");
    }

    private static void twoBlockDelivery(boolean reversed, boolean failures) throws Exception {
        Fixture f = new Fixture(2, pair(), 180);
        f.reversed = reversed;
        if (failures) f.failOnce.addAll(Set.of("request", "attach", "move", "rotate", "connect", "detach", "submit"));
        f.untilSubmitted(150);
        check(f.successfulConnects == 2 && f.successfulDetaches == 1, "Two agents must connect and the courier must detach before submission");
        check(f.submitted == 1 && f.score > 0, "A real two-block task must score");
        check(!failures || f.failOnce.isEmpty(), "Every requested action failure must actually be exercised: " + f.failOnce);
        f.tick();
        check(f.attachmentCount(0) == 0 && f.attachmentCount(1) == 0, "Submission must consume the complete assembly and free both agents");
    }

    private static void largerShapeWithReusableCourier() throws Exception {
        Map<Position, String> shape = new LinkedHashMap<>(pair());
        shape.put(Position.of(0, 2), "b2");
        shape.put(Position.of(1, 2), "b0");
        Fixture f = new Fixture(2, shape, 300);
        f.untilSubmitted(260);
        check(f.successfulConnects == 6 && f.successfulDetaches == 3, "One courier must make three separate confirmed deliveries for a four-block task");
        check(f.couriers.size() == 1, "The same courier must be reused after release");
    }

    private static void expirationReleasesAttachments() throws Exception {
        Fixture f = new Fixture(2, pair(), 90);
        f.untilConnected(100);
        // Expire a task while the agents are physically connected.
        call(f.state, "createTask", "assembly-task", -1, 1, pair());
        for (int i = 0; i < 15; i++) f.tick();
        check(f.submitted == 0 && f.attachmentCount(0) == 0 && f.attachmentCount(1) == 0,
                "An expired task must release both ends of a connected assembly");
    }

    private static void differentOrientationsAndRepeatedTypes() throws Exception {
        Map<Position, String> chain = new LinkedHashMap<>(pair());
        chain.put(Position.of(1, 1), "b0"); chain.put(Position.of(2, 1), "b1");
        Fixture repeated = new Fixture(2, chain, 240);
        repeated.untilSubmitted(180);
        check(repeated.successfulConnects == 4, "Repeated block types must keep distinct offsets and deliveries");
        Map<Position, String> north = new LinkedHashMap<>();
        north.put(Position.of(0, -1), "b0"); north.put(Position.of(-1, -1), "b2");
        Fixture oriented = new Fixture(2, north, 180);
        oriented.reversed = true;
        oriented.untilSubmitted(140);
        check(oriented.successfulConnects == 2, "The builder must orient the base and incoming block for a north-facing task");
    }

    private static void conflictingAndInvalidOffers() throws Exception {
        Fixture f = new Fixture(3, pair(), 180);
        f.beforeActions = () -> f.holdBuilders(100);
        f.tick();
        f.beforeActions = () -> {
            check(f.agents.get(0).mapTeamMembers().size() == 3, "Commitment tests need a verified three-agent map team");
            f.offer(0, 1, "old-round", "previous-simulation", f.step);
            f.offer(0, 1, "future", f.agents.get(0).mapSimulation(), f.step + 3);
            f.offer(0, 1, "stale", f.agents.get(0).mapSimulation(), f.step - 9);
            f.offer(0, 1, "first", f.agents.get(0).mapSimulation(), f.step);
            f.offer(2, 1, "second", f.agents.get(2).mapSimulation(), f.step);
        };
        f.tick();
        check(f.agents.get(0).received("first", "accepted") && f.agents.get(2).received("second", "rejected"),
                "A courier must commit to only one of two competing builders");
        for (String token : List.of("old-round", "future", "stale")) {
            check(!f.agents.get(0).received(token, "accepted"), "Invalid messages must not reserve an agent: " + token);
        }
    }

    private static void blockedRendezvousReplans() throws Exception {
        Fixture f = new Fixture(2, pair(), 240);
        f.addGoal(Position.of(8, 10));
        for (int i = 0; i < 8 && f.agents.stream().noneMatch(a -> a.messages.stream().anyMatch(p -> Observation.value(p.getParameters().get(3)).equals("offer"))); i++) f.tick();
        RecordingWorker recipient = f.agents.stream().filter(a -> a.messages.stream().anyMatch(p -> Observation.value(p.getParameters().get(3)).equals("offer"))).findFirst().orElseThrow();
        Percept offer = recipient.messages.stream().filter(p -> Observation.value(p.getParameters().get(3)).equals("offer")).findFirst().orElseThrow();
        ParameterList data = (ParameterList) offer.getParameters().get(4);
        int builder = Integer.parseInt(recipient.senders.get(offer).substring(2)) - 1;
        int originX = builder == 1 ? 13 : 10, originY = builder == 2 ? 14 : 10;
        List<Parameter> part = ((Function) ((Function) data.get(7)).getParameters().get(0)).getParameters();
        Position target = Position.of(originX + integer(data.get(3)) + integer(part.get(0)), originY + integer(data.get(4)) + integer(part.get(1)));
        call(call(f.grid, "obstacles"), "create", target);
        f.untilSubmitted(200);
        check(f.agents.stream().anyMatch(a -> a.strategyMetrics().getOrDefault("cancel.builder", 0L) > 0),
                "A permanently blocked footprint must relocate the build to another goal");
    }

    private static void lostRootReleasesTheGraph() throws Exception {
        Fixture f = new Fixture(2, pair(), 180);
        f.untilConnected(100);
        int builder = 1 - f.couriers.iterator().next();
        Object root = ((Set<?>) call(f.entities.get(builder), "getAttachments")).iterator().next();
        call(root, "destroy");
        for (int i = 0; i < 6; i++) f.tick();
        check(f.submitted == 0 && f.attachmentCount(0) == 0 && f.attachmentCount(1) == 0,
                "Destroying the root must discard indirect ownership and release the helper");
    }

    private static void isolatedWorkersKeepSoloScoring() throws Exception {
        Fixture f = new Fixture(2, pair(), 180);
        call(f.grid, "moveWithoutAttachments", f.entities.get(1), Position.of(30, 30));
        call(f.state, "createTask", "solo", 180, 1, Map.of(Position.of(0, 1), "b0"));
        f.untilSubmitted(80);
        check(f.successfulConnects == 0 && f.agents.get(0).mapTeamMembers().size() == 1,
                "An isolated worker must score solo without assigning work across unverified frames");
    }

    private static int integer(Parameter p) { return Integer.parseInt(Observation.value(p)); }

    private static void unavailableHelperReleasesBuilder() throws Exception {
        Fixture f = new Fixture(2, pair(), 180);
        f.untilConnected(100);
        int courier = f.couriers.iterator().next();
        f.offline.add(courier);
        for (int i = 0; i < 15; i++) f.tick();
        int builder = 1 - courier;
        check(f.submitted == 0 && f.attachmentCount(builder) == 0,
                "A builder must release its structure when a connected helper stops publishing");
    }

    private static Map<Position, String> pair() {
        Map<Position, String> shape = new LinkedHashMap<>();
        shape.put(Position.of(0, 1), "b0"); shape.put(Position.of(1, 1), "b1");
        return shape;
    }

    private static AssemblyCoordinator coordinator(MukkiAgent agent) throws Exception {
        java.lang.reflect.Field field = MukkiAgent.class.getDeclaredField("assembly"); field.setAccessible(true);
        return (AssemblyCoordinator) field.get(agent);
    }

    private static void wholeTaskAgreementAndParallelCollection() throws Exception {
        Map<Position, String> shape = new LinkedHashMap<>(pair());
        shape.put(Position.of(0, 2), "b2"); shape.put(Position.of(1, 2), "b0");
        Fixture f = new Fixture(4, shape, 300);
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); };
        for (int i = 1; i < f.agents.size(); i++) f.agents.get(i).holdOffers = true;
        for (int i = 0; i < 7; i++) f.tick();
        check(f.trace.stream().noneMatch(s -> s.contains(":request(") || s.contains(":attach(")),
                "No participant may collect before every assigned courier accepts the complete manifest");
        check(f.agents.stream().flatMap(a -> a.messages.stream()).anyMatch(p -> Observation.value(p.getParameters().get(3)).equals("offer")
                        && ((Function) ((ParameterList) p.getParameters().get(4)).get(8)).getParameters().size() == 3),
                "The initial agreement must name a delivery for all three remaining blocks");
        for (RecordingWorker agent : f.agents) agent.releaseOffers();
        int parallelLoaded = 0;
        for (int turn = 0; turn < 160 && f.submitted == 0; turn++) {
            f.tick();
            if (f.successfulConnects == 0) {
                int loaded = 0;
                for (int i = 1; i < f.agents.size(); i++) if (f.attachmentCount(i) == 1) loaded++;
                parallelLoaded = Math.max(parallelLoaded, loaded);
            }
        }
        check(f.submitted > 0 && parallelLoaded >= 2, "Different couriers must collect concurrently and finish the four-block task: " + f.trace);
    }

    private static void replacesHelperWithoutDiscardingRoot() throws Exception {
        Fixture f = new Fixture(3, pair(), 240);
        call(call(f.grid, "dispensers"), "create", Position.of(14, 13), "b1");
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); };
        for (int i = 0; i < 40 && coordinator(f.agents.get(0)).footprint().isEmpty(); i++) f.tick();
        check(!coordinator(f.agents.get(0)).footprint().isEmpty() && f.successfulConnects == 0, "Repair needs a collected builder root before connection");
        Object root = ((Set<?>) call(f.entities.get(0), "getAttachments")).iterator().next();
        int helper = -1;
        for (int i = 1; i < f.agents.size(); i++) if (coordinator(f.agents.get(i)).busy()) { helper = i; break; }
        check(helper > 0, "The initial agreement must have a courier");
        f.offline.add(helper);
        for (int i = 0; i < 30 && f.agents.get(0).strategyMetrics().getOrDefault("repairs", 0L) == 0; i++) f.tick();
        check(f.agents.get(0).strategyMetrics().getOrDefault("repairs", 0L) > 0
                        && ((Set<?>) call(f.entities.get(0), "getAttachments")).contains(root),
                "Replacing the missing courier must retain the original root");
        f.untilSubmitted(130);
        check(f.agents.get(0).strategyMetrics().getOrDefault("discardedBlocks", 0L) == 0, "A repaired build must score without discarding its root");
    }

    private static void hazardEscapePreservesAgreement() throws Exception {
        Fixture f = new Fixture(2, pair(), 240);
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); };
        for (int i = 0; i < 40 && coordinator(f.agents.get(0)).footprint().isEmpty(); i++) f.tick();
        check(!coordinator(f.agents.get(0)).footprint().isEmpty(), "The warning test requires confirmed stock");
        f.beforeActions = () -> {
            java.lang.reflect.Field mapField = MukkiAgent.class.getDeclaredField("map"); mapField.setAccessible(true);
            LocalMap map = (LocalMap) mapField.get(f.agents.get(0));
            java.lang.reflect.Field cells = LocalMap.class.getDeclaredField("cells"); cells.setAccessible(true);
            java.lang.reflect.Field pose = MukkiAgent.class.getDeclaredField("position"); pose.setAccessible(true);
            Object cell = ((Map<?, ?>) cells.get(map)).get(map.topology().key((Point) pose.get(f.agents.get(0))));
            java.lang.reflect.Field marked = cell.getClass().getDeclaredField("marked"); marked.setAccessible(true); marked.setBoolean(cell, true);
        };
        f.tick();
        check(f.lastActions.get(0).getName().equals("move") && !coordinator(f.agents.get(0)).footprint().isEmpty(),
                "A warning must move the loaded builder instead of discarding its block");
        f.untilSubmitted(130);
        check(f.agents.get(0).strategyMetrics().getOrDefault("cancel.builder", 0L) == 0, "The warning must preserve the agreed task");
    }

    private static void parallelFeasibleSquads() throws Exception {
        Fixture f = new Fixture(6, pair(), 240);
        call(f.state, "createTask", "assembly-task", 240, 10, pair());
        f.addGoal(Position.of(18, 10));
        call(call(f.grid, "dispensers"), "create", Position.of(19, 10), "b0");
        call(call(f.grid, "dispensers"), "create", Position.of(22, 11), "b1");
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); f.allowBuilder(3); };
        int peak = 0;
        for (int step = 0; step < 120 && f.submitted < 2; step++) {
            f.tick(); int builders = 0;
            for (RecordingWorker worker : f.agents) if (coordinator(worker).state().startsWith("BUILD/")) builders++;
            peak = Math.max(peak, builders);
        }
        check(peak >= 2 && f.submitted >= 2, "Distinct feasible sites must support simultaneous squads: " + f.trace);
    }

    private static void passiveTrafficRepairsDelivery() throws Exception {
        Fixture f = new Fixture(3, pair(), 240);
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); };
        for (int i = 0; i < 40 && coordinator(f.agents.get(0)).footprint().isEmpty(); i++) f.tick();
        check(!coordinator(f.agents.get(0)).footprint().isEmpty() && !coordinator(f.agents.get(2)).busy(),
                "The traffic fixture needs a root, an assigned courier, and a free bystander");
        Percept offer = f.agents.get(1).messages.stream().filter(p -> Observation.value(p.getParameters().get(3)).equals("offer")).findFirst().orElseThrow();
        ParameterList data = (ParameterList) offer.getParameters().get(4);
        Function slot = (Function) ((Function) data.get(8)).getParameters().get(0);
        List<Parameter> delivery = ((Function) slot.getParameters().get(2)).getParameters();
        Position blocked = Position.of(10 + integer(delivery.get(4)), 10 + integer(delivery.get(5)));
        call(f.grid, "moveWithoutAttachments", f.entities.get(2), blocked);
        f.offline.add(2); // A passive body, with no interference strategy or attacks.
        f.untilSubmitted(130);
        check(f.agents.get(0).strategyMetrics().getOrDefault("repairs", 0L) > 0
                        && f.agents.get(0).strategyMetrics().getOrDefault("discardedBlocks", 0L) == 0,
                "A passive blocker must cause a new delivery pose while preserving collected work");
    }

    private static void connectedCourierEscapesAfterDetach() throws Exception {
        Fixture f = new Fixture(2, pair(), 240);
        f.beforeActions = () -> { f.holdBuilders(200); f.allowBuilder(0); };
        f.untilConnected(100);
        for (int turn = 0; turn < 2; turn++) {
            f.beforeActions = () -> {
                java.lang.reflect.Field mapField = MukkiAgent.class.getDeclaredField("map"); mapField.setAccessible(true);
                LocalMap map = (LocalMap) mapField.get(f.agents.get(1));
                java.lang.reflect.Field cells = LocalMap.class.getDeclaredField("cells"); cells.setAccessible(true);
                java.lang.reflect.Field pose = MukkiAgent.class.getDeclaredField("position"); pose.setAccessible(true);
                Object cell = ((Map<?, ?>) cells.get(map)).get(map.topology().key((Point) pose.get(f.agents.get(1))));
                java.lang.reflect.Field marked = cell.getClass().getDeclaredField("marked"); marked.setAccessible(true); marked.setBoolean(cell, true);
            };
            f.tick();
            check(f.lastActions.get(1).getName().equals(turn == 0 ? "detach" : "move"),
                    "A connected courier must detach once, confirm release, then escape the warning");
        }
        f.untilSubmitted(80);
        check(f.agents.get(0).strategyMetrics().getOrDefault("cancel.builder", 0L) == 0, "The warning must not cancel a physically completed delivery");
    }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }

    private static final class RecordingWorker extends MukkiAgent {
        final List<Percept> messages = new ArrayList<>();
        final Map<Percept, String> senders = new HashMap<>();
        final List<Map.Entry<Percept, String>> held = new ArrayList<>();
        boolean holdOffers;
        RecordingWorker(String name, MailService mail) { super(name, mail); }
        @Override public void handleMessage(Percept message, String sender) {
            if (message.getName().equals("assembly")) { messages.add(message); senders.put(message, sender); }
            if (holdOffers && message.getName().equals("assembly") && Observation.value(message.getParameters().get(3)).equals("offer")) {
                held.add(Map.entry(message, sender)); return;
            }
            super.handleMessage(message, sender);
        }
        void releaseOffers() {
            holdOffers = false;
            for (var entry : held) super.handleMessage(entry.getKey(), entry.getValue());
            held.clear();
        }
        boolean received(String token, String operation) {
            return messages.stream().anyMatch(p -> Observation.value(p.getParameters().get(2)).equals(token)
                    && Observation.value(p.getParameters().get(3)).equals(operation));
        }
    }

    @FunctionalInterface private interface BeforeActions { void run() throws Exception; }

    private static final class Fixture {
        final Bridge bridge = new Bridge();
        final MailService mail = new MailService();
        final List<RecordingWorker> agents = new ArrayList<>();
        final List<Object> entities = new ArrayList<>();
        final List<List<Percept>> initial = new ArrayList<>(), previous = new ArrayList<>();
        final Set<String> failOnce = new HashSet<>();
        final Set<Integer> offline = new HashSet<>(), couriers = new HashSet<>();
        final List<String> trace = new ArrayList<>();
        final List<Action> lastActions = new ArrayList<>();
        final Object simulation, state, grid;
        int step, submitted, successfulConnects, successfulDetaches;
        long score;
        boolean reversed;
        BeforeActions beforeActions;

        Fixture(int count, Map<Position, String> shape, int duration) throws Exception {
            Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, 17L);
            JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                    .getJSONArray("match").getJSONObject(0);
            config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
            config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json")))).getJSONObject("regulation").put("chance", 0);
            config.put("grid", new JSONObject().put("width", 40).put("height", 40).put("instructions", new JSONArray())
                    .put("goals", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]")).put("moveProbability", 0))
                    .put("roleZones", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]"))));
            config.put("dispensers", new JSONArray("[0,0]"));
            config.put("entities", new JSONObject().put("standard", count));
            config.put("randomFail", 0);
            config.getJSONObject("tasks").put("concurrent", 0);
            config.getJSONObject("events").put("chance", 0);
            Object team = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("MG");
            for (int i = 0; i < count; i++) call(team, "addAgent", "engine-" + i, "");
            simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
            Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", 500, config, Set.of(team));
            state = call(simulation, "getState"); grid = call(state, "grid");
            Position[] origins = {Position.of(10, 10), Position.of(13, 10), Position.of(10, 14), Position.of(18, 10), Position.of(21, 10), Position.of(18, 14)};
            for (int i = 0; i < count; i++) {
                RecordingWorker agent = new RecordingWorker("MG" + (i + 1), mail);
                MapTeamTest.register(mail, agent, "configured-faction"); agents.add(agent);
                Object entity = call(call(grid, "entities"), "getByName", "engine-" + i);
                entities.add(entity);
                call(grid, "moveWithoutAttachments", entity, origins[i]);
                call(entity, "setRole", call(call(grid, "entities"), "getRole", "worker"));
                initial.add(bridge.initial((SimStartMessage) starts.get("engine-" + i)));
                previous.add(List.of());
            }
            addGoal(Position.of(10, 10));
            call(call(grid, "dispensers"), "create", Position.of(11, 10), "b0");
            call(call(grid, "dispensers"), "create", Position.of(14, 11), "b1");
            call(call(grid, "dispensers"), "create", Position.of(12, 13), "b2");
            call(state, "createTask", "assembly-task", duration, 1, shape);
        }

        void addGoal(Position center) throws Exception {
            Object goal = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                    .filter(e -> ((Enum<?>) e).name().equals("GOAL")).findFirst().orElseThrow();
            call(grid, "addZone", goal, center, 1);
        }

        void offer(int builder, int recipient, String token, String simulation, int sentStep) {
            int originY = builder == 2 ? 14 : 10;
            Function delivery = new Function("delivery", new Numeral(4), new Numeral(11 - originY), new Numeral(4), new Numeral(10 - originY),
                    new Numeral(2), new Numeral(11 - originY), new Numeral(-1), new Numeral(0), new Numeral(10));
            Function base = new Function("delivery", new Numeral(1), new Numeral(10 - originY), new Numeral(0), new Numeral(10 - originY),
                    new Numeral(0), new Numeral(10 - originY), new Numeral(0), new Numeral(1), new Numeral(4));
            int taskDeadline = new Observation(agents.get(recipient).getPercepts()).tasks.stream().filter(t -> t.name().equals("assembly-task")).findFirst().orElseThrow().deadline();
            ParameterList data = new ParameterList(new Numeral(0), new Identifier("assembly-task"), new Numeral(taskDeadline),
                    new Numeral(0), new Numeral(10 - originY), new Numeral(0), new Numeral(100),
                    new Function("parts", new Function("part", new Numeral(1), new Numeral(1), new Identifier("b1"), new Numeral(0), new Numeral(1))),
                    new Function("slots", new Function("slot", new Numeral(0), new Identifier(agents.get(recipient).getName()), delivery,
                            new Numeral(2), new Numeral(10 - originY), new Numeral(20))), base);
            mail.sendMessage(new Percept("assembly", new Identifier(simulation), new Numeral(sentStep), new Identifier(token),
                    new Identifier("offer"), data), agents.get(recipient).getName(), agents.get(builder).getName());
        }

        void holdBuilders(int until) throws Exception {
            java.lang.reflect.Field coordinator = MukkiAgent.class.getDeclaredField("assembly"); coordinator.setAccessible(true);
            java.lang.reflect.Field retry = AssemblyCoordinator.class.getDeclaredField("retryAfter"); retry.setAccessible(true);
            for (RecordingWorker agent : agents) retry.setInt(coordinator.get(agent), until);
        }
        void allowBuilder(int index) throws Exception {
            java.lang.reflect.Field retry = AssemblyCoordinator.class.getDeclaredField("retryAfter"); retry.setAccessible(true);
            retry.setInt(coordinator(agents.get(index)), 0);
        }

        void tick() throws Exception {
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            for (int i = 0; i < agents.size(); i++) {
                if (offline.contains(i)) continue;
                RequestActionMessage snapshot = (RequestActionMessage) snapshots.get("engine-" + i);
                snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                List<Percept> percepts = new ArrayList<>(initial.get(i));
                percepts.add(new Percept("simStart"));
                percepts.addAll(bridge.snapshot(new StepPercept(snapshot.makeContent())));
                score = new Observation(percepts).score;
                agents.get(i).setPercepts(percepts, previous.get(i)); previous.set(i, percepts);
            }
            for (int i = 0; i < agents.size(); i++) if (!offline.contains(i)) agents.get(i).prepareStep();
            if (beforeActions != null) {
                BeforeActions hook = beforeActions; beforeActions = null; hook.run();
            }
            Map<String, ActionMessage> actions = new HashMap<>();
            lastActions.clear(); for (int i = 0; i < agents.size(); i++) lastActions.add(null);
            Map<Integer, ActionMessage> failures = new HashMap<>();
            for (int order = 0; order < agents.size(); order++) {
                int i = reversed ? agents.size() - order - 1 : order;
                Action action = offline.contains(i) ? new Action("skip") : agents.get(i).step();
                lastActions.set(i, action);
                if (!offline.contains(i) && Set.of("request", "attach").contains(action.getName()) && coordinator(agents.get(i)).busy())
                    check(coordinator(agents.get(i)).committed(), "An assembly collection action requires the full agreement");
                check(action != null && (offline.contains(i) || agents.get(i).step() == null), "Each request must have exactly one action");
                trace.add(step + "/" + i + ":" + action.toProlog());
                ActionMessage message = new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content"));
                if (failOnce.remove(action.getName())) {
                    failures.put(i, message);
                    message = new ActionMessage(bridge.actionToJSON(step, new Action("skip")).getJSONObject("content"));
                }
                actions.put("engine-" + i, message);
            }
            call(simulation, "step", step, actions);
            for (Map.Entry<Integer, ActionMessage> failure : failures.entrySet()) {
                call(entities.get(failure.getKey()), "setNewAction", failure.getValue());
                call(entities.get(failure.getKey()), "setLastActionResult", "failed_random");
            }
            for (int i = 0; i < entities.size(); i++) {
                Object entity = entities.get(i);
                if (!call(entity, "getLastActionResult").equals("success")) continue;
                String name = (String) call(entity, "getLastAction");
                if (name.equals("connect")) successfulConnects++;
                if (name.equals("detach")) { successfulDetaches++; couriers.add(i); }
                if (name.equals("submit")) submitted++;
            }
            step++;
        }

        void untilSubmitted(int limit) throws Exception {
            for (int i = 0; i < limit && submitted == 0; i++) tick();
            // Score arrives in the following real snapshot.
            if (submitted > 0) tick();
            check(submitted > 0, "Assembly did not submit: " + trace);
        }

        void untilConnected(int limit) throws Exception {
            for (int i = 0; i < limit && successfulConnects == 0; i++) tick();
            check(successfulConnects > 0, "Assembly did not connect: " + trace);
            for (int i = 0; i < entities.size(); i++) {
                for (Object direct : (Set<?>) call(entities.get(i), "getAttachments")) {
                    if (call(direct, "getBlockType").equals("b1")) couriers.add(i);
                }
            }
        }

        int attachmentCount(int index) throws Exception { return ((Set<?>) call(entities.get(index), "collectAllAttachments", false)).size(); }
    }
}
