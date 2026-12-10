package massim.javaagents.agents;

import eis.iilang.*;
import massim.eismassim.entities.ScenarioEntity;
import massim.javaagents.MailService;
import massim.protocol.data.Position;
import massim.protocol.messages.*;
import massim.protocol.messages.scenario.StepPercept;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import static massim.javaagents.agents.LocalMap.*;
import static massim.javaagents.agents.TurtleAgentTest.call;

/** Real two-faction engine benchmark. Hidden state is used only by the recorder.
 * Args: opponent (self/adaptive/mmd), turtles (0..2), profile (scarce/plentiful),
 * seed, steps, side (A/B), output directory. MMD uses its original TCP client.
 */
public final class HeadToHeadMatch {
    private static final int TEAM_SIZE = Integer.getInteger("benchmark.teamSize", 10);
    private static final class Player {
        final String identity, side;
        final Agent agent;
        final Object entity;
        final Point origin;
        final boolean ours;
        boolean turtle, everTurtle;
        final JSONObject stats = new JSONObject();
        List<Percept> previous = List.of();
        Player(String identity, String side, Agent agent, Object entity, boolean ours, boolean turtle) throws Exception {
            this.identity = identity; this.side = side; this.agent = agent; this.entity = entity;
            this.ours = ours; this.turtle = this.everTurtle = turtle; origin = point(entity);
            if (ours) stats.put("agent", agent.getName()).put("firstFullShellStep", -1).put("firstGuardStep", -1)
                    .put("fullShellTurns", 0).put("guardTurns", 0).put("deactivatedTurns", 0)
                    .put("enemyNearbyTurns", 0).put("friendlyNearbyTurns", 0).put("successfulRotationsNearEnemy", 0);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 7 || args.length > 8) throw new IllegalArgumentException("opponent turtles profile seed steps side output [policyStaffing]");
        PrintStream output = System.out;
        JSONObject result;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            result = run(args);
        } finally { System.setOut(output); }
        System.out.println(result.toString());
    }

    private static JSONObject run(String[] args) throws Exception {
        String opponent = args[0], profile = args[2], ourSide = args[5];
        int turtles = Integer.parseInt(args[1]), steps = Integer.parseInt(args[4]);
        int executedSteps = Math.min(steps, Integer.getInteger("benchmark.maxExecutedSteps", steps));
        long seed = Long.parseLong(args[3]);
        int dynamicCap = Integer.getInteger("benchmark.dynamicCap", -1);
        int effectiveDynamicCap = -1;
        String policyFile = System.getProperty("benchmark.turtlePolicy", "javaagents/conf/MukkiAgents/javaagentsconfig.json");
        JSONObject policyJSON = new JSONObject(Files.readString(Path.of(policyFile)));
        JSONObject policySettings = policyJSON.optJSONObject("turtle-policy", policyJSON);
        if (!Set.of("self", "adaptive", "mmd").contains(opponent) || turtles < 0 || turtles > 2
                || !Set.of("scarce", "plentiful").contains(profile) || !Set.of("A", "B").contains(ourSide)
                || steps <= 0 || executedSteps <= 0 || TEAM_SIZE < 1 || TEAM_SIZE > 40) throw new IllegalArgumentException("Invalid benchmark arguments");
        Path directory = Path.of(args[6]);
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("turtle-policy.json"), policySettings.toString(2));
        Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, seed);
        JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                .getJSONArray("match").getJSONObject(0);
        config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
        config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json"))));
        config.put("randomSeed", seed).put("steps", steps).put("entities", new JSONObject().put("standard", TEAM_SIZE));
        int mapSize = Integer.getInteger("benchmark.mapSize", 0);
        if (mapSize > 0) config.getJSONObject("grid").put("width", mapSize).put("height", mapSize);
        int minimumTask = Integer.getInteger("benchmark.minTaskSize", config.getJSONObject("tasks").getJSONArray("size").getInt(0));
        int maximumTask = Integer.getInteger("benchmark.maxTaskSize", config.getJSONObject("tasks").getJSONArray("size").getInt(1));
        if (minimumTask < 1 || maximumTask < minimumTask || maximumTask > 4) throw new IllegalArgumentException("Invalid task size bounds");
        config.getJSONObject("tasks").put("size", new JSONArray(List.of(minimumTask, maximumTask)));
        int blockTypes = Integer.getInteger("benchmark.blockTypes", 0);
        if (blockTypes > 0) config.put("blockTypes", new JSONArray(List.of(blockTypes, blockTypes)));
        int eventChance = Integer.getInteger("benchmark.eventChance", -1);
        if (eventChance >= 0) config.getJSONObject("events").put("chance", eventChance);
        if (profile.equals("scarce")) config.put("dispensers", new JSONArray(List.of(1, 3)));
        Files.writeString(directory.resolve("config.json"), config.toString(2));
        Set<Object> teams = new LinkedHashSet<>();
        for (String side : List.of("A", "B")) {
            Object team = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance(side);
            for (int i = 1; i <= TEAM_SIZE; i++) call(team, "addAgent", "agent" + side + i, "1");
            teams.add(team);
        }
        Object simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
        Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", steps, config, teams);
        Object grid = call(call(simulation, "getState"), "grid");
        MapTopology truth = new MapTopology(config.getJSONObject("grid").getInt("width"), config.getJSONObject("grid").getInt("height"));
        JSONObject initial = (JSONObject) call(simulation, "getSnapshot");
        Files.writeString(directory.resolve("initial-state.json"), initial.toString());
        String initialHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical(initial).getBytes(StandardCharsets.UTF_8)));
        Bridge bridge = new Bridge();
        List<Player> players = new ArrayList<>();
        List<MailService> mailServices = new ArrayList<>();
        Map<String, Player> localByName = new HashMap<>();
        JSONArray startPositions = new JSONArray();
        for (String side : List.of("A", "B")) {
            boolean ours = side.equals(ourSide);
            MailService mail = new MailService(); // physically separate team communication
            mailServices.add(mail);
            mail.turtles().configurePolicy(policySettings);
            if (ours) mail.turtles().dynamicCap(dynamicCap);
            mail.turtles().configureDispenserUpperBound(config.getJSONArray("dispensers").getInt(1));
            if (ours) effectiveDynamicCap = mail.turtles().activeCap();
            mail.turtles().configureDamage(config.getJSONArray("clearDamage").getInt(1), config.getInt("stepRecharge"));
            for (int i = 1; i <= TEAM_SIZE; i++) {
                String identity = "agent" + side + i;
                Object entity = call(call(grid, "entities"), "getByName", identity);
                boolean turtle = ours && i > TEAM_SIZE - turtles;
                String name = (ours ? "MG" : "OP") + i;
                Agent agent = turtle ? new TurtleAntic2(name, mail) : ours || opponent.equals("self")
                        ? new MukkiAgent(name, mail) : opponent.equals("adaptive") ? new AdaptiveScorer(name, mail) : null;
                if (agent instanceof MukkiAgent worker) worker.dynamicTurtles(ours && args.length == 8 && Boolean.parseBoolean(args[7]));
                if (agent != null) MapTeamTest.register(mail, agent, side);
                Player player = new Player(identity, side, agent, entity, ours, turtle);
                players.add(player);
                if (agent != null) localByName.put(name, player);
                startPositions.put(new JSONObject().put("identity", identity).put("x", player.origin.x()).put("y", player.origin.y()));
            }
        }
        JSONObject totals = new JSONObject();
        for (String metric : List.of("oursBankCollections", "oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors",
                "oursMapPositionErrors", "oursDeniedCollectionActionsByTurtle", "oursFailedMovesIntoTurtle", "maxActiveTurtles", "activeTurtleTurns",
                "oursLateActions", "opponentLateActions")) totals.put(metric, 0);
        JSONArray scoreHistory = new JSONArray(), submissions = new JSONArray(), integrityErrors = new JSONArray();
        JSONArray attachmentErrors = new JSONArray();
        long maxPlanningMs = 0, maxPreparationMs = 0, maxAgentPlanningMs = 0, maxMmdMs = 0, started = System.nanoTime();
        JSONArray slowTurns = new JSONArray();
        int overBudgetTurns = 0;
        String enemySide = ourSide.equals("A") ? "B" : "A";
        MmdClient external = opponent.equals("mmd") ? new MmdClient(directory, enemySide, seed) : null;
        try {
            for (int step = 0; step < executedSteps; step++) {
                Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
                Map<String, Observation> observations = new HashMap<>();
                Map<String, Point> before = new HashMap<>();
                for (Player p : players) {
                    RequestActionMessage request = (RequestActionMessage) snapshots.get(p.identity);
                    request.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                    before.put(p.identity, point(p.entity));
                    // The recorder may parse both sides, but each controller gets only its own request.
                    List<Percept> percepts = new ArrayList<>(bridge.initial((SimStartMessage) starts.get(p.identity)));
                    percepts.add(new Percept("simStart"));
                    percepts.addAll(bridge.snapshot(new StepPercept(request.makeContent())));
                    observations.put(p.identity, new Observation(percepts));
                    if (p.agent != null) {
                        p.agent.setPercepts(percepts, p.previous);
                        p.previous = percepts;
                    }
                }
                if (external != null) {
                    if (step == 0) external.connect(starts, snapshots);
                    else external.sendRequests(snapshots);
                }
                Map<Point, Player> shellTiles = new HashMap<>();
                Set<Point> targets = new HashSet<>();
                for (Player p : players) {
                    p.turtle = p.agent instanceof TurtleAnt || p.agent instanceof MukkiAgent w && w.isTurtling();
                    p.everTurtle |= p.turtle;
                }
                int activeTurtles = (int) players.stream().filter(p -> p.ours && p.turtle).count();
                totals.put("maxActiveTurtles", Math.max(totals.getInt("maxActiveTurtles"), activeTurtles));
                totals.put("activeTurtleTurns", totals.getInt("activeTurtleTurns") + activeTurtles);
                for (Player p : players) if (p.turtle) {
                    Observation o = observations.get(p.identity);
                    Point target = turtleTarget(p, truth);
                    if (target != null) {
                        targets.add(target);
                        p.stats.put("target", new JSONArray(List.of(target.x(), target.y())));
                    }
                    int shell = 0;
                    shellTiles.put(key(before.get(p.identity), truth), p);
                    for (Object attached : (Set<?>) call(p.entity, "getAttachments")) {
                        if (!attached.getClass().getSimpleName().equals("Block")) continue;
                        shell++;
                        shellTiles.put(key(point(attached), truth), p);
                    }
                    if (shell >= 3) {
                        increment(p.stats, "fullShellTurns");
                        if (p.stats.getInt("firstFullShellStep") < 0) p.stats.put("firstFullShellStep", step);
                        if (target != null && (truth.distance(before.get(p.identity), target) == 0
                                || p.stats.getInt("firstGuardStep") >= 0 && truth.distance(before.get(p.identity), target) <= 1)) {
                            increment(p.stats, "guardTurns");
                            if (p.stats.getInt("firstGuardStep") < 0) p.stats.put("firstGuardStep", step);
                        }
                    }
                    if (o.deactivated) increment(p.stats, "deactivatedTurns");
                    if (nearby(players, p, before, truth, false)) increment(p.stats, "enemyNearbyTurns");
                    if (nearby(players, p, before, truth, true)) increment(p.stats, "friendlyNearbyTurns");
                }
                long planningStart = System.nanoTime();
                mailServices.forEach(m -> m.maps().beginBatch());
                try { players.stream().filter(p -> p.agent != null).forEach(p -> p.agent.prepareStep()); }
                finally { mailServices.forEach(m -> m.maps().endBatch()); }
                long preparationMs = (System.nanoTime() - planningStart) / 1_000_000;
                maxPreparationMs = Math.max(maxPreparationMs, preparationMs);
                Set<Point> bankTiles = new HashSet<>();
                for (Player p : players) if (p.turtle) {
                    for (TurtleTeam.Bank b : p.agent.turtles().banks(p.agent, step)) if (b.owner().equals(p.agent.getName()) && b.donation() != null)
                        bankTiles.add(key(b.donation().add(p.origin), truth));
                }
                for (Player p : players) if (p.agent != null) {
                    if (p.agent instanceof MukkiAgent || p.agent instanceof TurtleAnt) {
                        var poseField = (p.agent instanceof MukkiAgent ? MukkiAgent.class : TurtleAnt.class).getDeclaredField("position");
                        poseField.setAccessible(true);
                        if (!truth.key((Point) poseField.get(p.agent)).equals(truth.key(before.get(p.identity).subtract(p.origin))))
                            increment(totals, (p.ours ? "ours" : "opponent") + "OwnPositionErrors");
                    }
                    for (MapSyncManager.Peer peer : p.agent.mapPeers(0)) {
                        Player other = localByName.get(peer.name());
                        require(other != null && other.side.equals(p.side), "Map team crossed faction boundary");
                        Point expected = before.get(other.identity).subtract(p.origin);
                        if (!truth.key(peer.position()).equals(truth.key(expected))) {
                            increment(totals, (p.ours ? "ours" : "opponent") + "MapPositionErrors");
                            if (integrityErrors.length() < 100) integrityErrors.put(new JSONObject().put("step", step)
                                    .put("receiver", p.agent.getName()).put("peer", peer.name())
                                    .put("reported", peer.position().toString()).put("expected", expected.toString())
                                    .put("receiverOrigin", p.origin.toString()).put("peerEntity", other.identity)
                                    .put("receiverEntity", p.identity).put("peerLastAction", call(other.entity, "getLastAction"))
                                    .put("peerLastResult", call(other.entity, "getLastActionResult")));
                        }
                    }
                }
                Map<String, ActionMessage> actions = new LinkedHashMap<>();
                // Reverse team planning order on alternate turns to avoid a fixed local scheduling advantage.
                List<Player> planningOrder = new ArrayList<>(players);
                if (step % 2 == 1) Collections.rotate(planningOrder, TEAM_SIZE);
                for (Player p : planningOrder) if (p.agent != null) {
                    long agentStart = System.nanoTime();
                    Action action = p.agent.step();
                    maxAgentPlanningMs = Math.max(maxAgentPlanningMs, (System.nanoTime() - agentStart) / 1_000_000);
                    if (observations.get(p.identity).actionDeadline > 0
                            && System.currentTimeMillis() > observations.get(p.identity).actionDeadline)
                        increment(totals, p.ours ? "oursLateActions" : "opponentLateActions");
                    require(action != null, "Agent did not answer its request");
                    actions.put(p.identity, new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content")));
                }
                long planningMs = (System.nanoTime() - planningStart) / 1_000_000;
                maxPlanningMs = Math.max(maxPlanningMs, planningMs);
                if (planningMs > 1500 && slowTurns.length() < 100) slowTurns.put(new JSONObject()
                        .put("step", step).put("preparationMs", preparationMs).put("combinedMs", planningMs));
                if (external != null) {
                    long elapsed = external.readActions(step, actions);
                    maxMmdMs = Math.max(maxMmdMs, elapsed);
                    if (elapsed > 2000) overBudgetTurns++;
                }
                require(actions.size() == 2 * TEAM_SIZE, "A match requires twenty actions every turn");
                Map<String, Point> actionTargets = new HashMap<>();
                for (Player p : players) {
                    JSONObject action = actions.get(p.identity).makeContent();
                    String type = action.getString("type");
                    JSONArray params = action.getJSONArray("p");
                    if ((type.equals("request") || type.equals("attach")) && !params.isEmpty())
                        actionTargets.put(p.identity, key(before.get(p.identity).add(direction(params.getString(0)).offset), truth));
                }
                call(simulation, "step", step, actions);
                for (Player p : players) {
                    JSONObject action = actions.get(p.identity).makeContent();
                    String type = action.getString("type"), result = (String) call(p.entity, "getLastActionResult");
                    String prefix = p.ours ? "ours" : "opponent";
                    increment(totals, prefix + "Actions");
                    if (!result.equals("success")) increment(totals, prefix + "FailedActions");
                    if (type.equals("request") || type.equals("attach")) {
                        Point target = actionTargets.get(p.identity);
                        if (result.equals("success")) increment(totals, prefix + (type.equals("attach") ? "Collections" : "Requests"));
                        if (!p.turtle && target != null && type.equals("attach") && result.equals("success") && (shellTiles.containsKey(target) || bankTiles.contains(target)))
                            increment(totals, prefix + "BankCollections");
                        if (!p.turtle && target != null && targets.contains(target) && result.equals("success") && type.equals("attach"))
                            increment(totals, prefix + "CollectionsAtTurtleTargets");
                        if (!p.turtle && !result.equals("success") && !result.equals("failed_random")
                                && target != null && shellTiles.containsKey(target))
                            increment(totals, prefix + "DeniedCollectionActionsByTurtle");
                    }
                    if (!p.turtle && type.equals("move") && !result.equals("success") && !result.equals("failed_random")) {
                        Point dest = before.get(p.identity);
                        boolean direct = false;
                        for (Object param : action.getJSONArray("p")) {
                            dest = dest.add(direction(param.toString()).offset);
                            direct |= shellTiles.containsKey(key(dest, truth));
                        }
                        if (direct) increment(totals, prefix + "FailedMovesIntoTurtle");
                    }
                    if (p.turtle && type.equals("rotate") && result.equals("success")
                            && nearby(players, p, before, truth, false)) increment(p.stats, "successfulRotationsNearEnemy");
                    if (type.equals("submit") && result.equals("success")) {
                        increment(totals, prefix + "Submissions");
                        String taskName = action.getJSONArray("p").getString(0);
                        int size = observations.get(p.identity).tasks.stream().filter(t -> t.name().equals(taskName))
                                .findFirst().orElseThrow().requirements().size();
                        submissions.put(new JSONObject().put("step", step).put("team", prefix).put("agent", p.identity)
                                .put("task", taskName).put("blocks", size));
                    }
                }
                for (Player p : players) if (p.turtle) {
                    Set<?> shell = (Set<?>) call(p.entity, "getAttachments");
                    for (Player customer : players) if (customer != p && customer.side.equals(p.side)) {
                        Set<?> attached = (Set<?>) call(customer.entity, "getAttachments");
                        if (shell.stream().anyMatch(attached::contains)) {
                            increment(totals, "oursSharedTurtleAttachmentTurns");
                            if (attachmentErrors.length() < 100) attachmentErrors.put(new JSONObject().put("step", step)
                                    .put("turtle", p.identity).put("customer", customer.identity)
                                    .put("turtleTarget", Objects.toString(turtleTarget(p, truth)))
                                    .put("turtlePosition", point(p.entity).toString()).put("customerPosition", point(customer.entity).toString())
                                    .put("turtleAction", actions.get(p.identity).makeContent()).put("customerAction", actions.get(customer.identity).makeContent())
                                    .put("turtleResult", call(p.entity, "getLastActionResult")).put("customerResult", call(customer.entity, "getLastActionResult")));
                        }
                    }
                }
                if ((step + 1) % 100 == 0 || step == executedSteps - 1) scoreHistory.put(new JSONObject()
                        .put("completedSteps", step + 1).put("result", call(simulation, "getResult")));
                if ((step + 1) % 100 == 0) System.err.println("Engine match: " + (step + 1) + "/" + executedSteps
                        + " turns, peak preparation=" + maxPreparationMs + "ms, peak combined=" + maxPlanningMs + "ms");
            }
            JSONObject rawResult = (JSONObject) call(simulation, "getResult");
            long ourScore = rawResult.getJSONObject(ourSide).getLong("score"), enemyScore = rawResult.getJSONObject(enemySide).getLong("score");
            JSONArray turtleStats = new JSONArray();
            int adaptiveSwitches = 0;
            JSONArray liveProfiles = new JSONArray();
            JSONArray strategyMetrics = new JSONArray();
            for (Player p : players) {
                if (p.agent instanceof MukkiAgent worker) {
                    // Reflection permits an unchanged baseline controller to run against this recorder.
                    JSONObject counters = new JSONObject();
                    try {
                        var method = worker.getClass().getDeclaredMethod("strategyMetrics"); method.setAccessible(true);
                        counters = new JSONObject((Map<?, ?>) method.invoke(worker));
                    } catch (NoSuchMethodException absentInBaseline) { }
                    strategyMetrics.put(new JSONObject().put("agent", p.agent.getName()).put("team", p.ours ? "ours" : "opponent").put("counters", counters));
                }
                if (p.ours && p.agent != null) liveProfiles.put(new JSONObject().put("agent", p.agent.getName())
                        .put("profile", p.agent.turtles().liveProfile(p.agent)));
                if (p.everTurtle) {
                    p.stats.put("finalEnergy", call(p.entity, "getEnergy"));
                    if (p.agent instanceof MukkiAgent worker) {
                        JSONArray transitions = new JSONArray();
                        for (MukkiAgent.TurtleEvent event : worker.turtleEvents()) transitions.put(new JSONObject()
                                .put("step", event.step()).put("event", event.event()).put("target", event.target().toString()).put("reason", event.reason()));
                        p.stats.put("transitions", transitions);
                    }
                    turtleStats.put(p.stats);
                }
                if (p.agent instanceof AdaptiveScorer adaptive) adaptiveSwitches += adaptive.sourceSwitches;
            }
            JSONObject summary = new JSONObject().put("opponent", opponent).put("turtles", turtles).put("profile", profile)
                    .put("policyStaffing", args.length == 8 && Boolean.parseBoolean(args[7]))
                    .put("dynamicCap", dynamicCap).put("policySettings", policySettings)
                    .put("effectiveDynamicCap", effectiveDynamicCap)
                    .put("planningBudgetMs", Long.getLong("mukki.planningBudgetMillis", 35L))
                    .put("searchNodesPerTurn", Integer.getInteger("mukki.searchNodesPerTurn", -1))
                    .put("seed", seed).put("steps", executedSteps).put("matchHorizon", steps).put("teamSize", TEAM_SIZE)
                    .put("liveMatchProfiles", liveProfiles).put("ourSide", ourSide).put("ourScore", ourScore)
                    .put("strategyMetrics", strategyMetrics)
                    .put("opponentScore", enemyScore).put("margin", ourScore - enemyScore).put("metrics", totals)
                    .put("turtleMetrics", turtleStats).put("adaptiveSourceSwitches", adaptiveSwitches)
                    .put("initialStateHash", initialHash).put("startPositions", startPositions)
                    .put("maxLocalTeamPlanningMs", maxPlanningMs).put("maxMmdTurnMs", maxMmdMs)
                    .put("maxPreparationMs", maxPreparationMs).put("maxAgentPlanningMs", maxAgentPlanningMs).put("slowTurns", slowTurns)
                    .put("mmdTurnsOver2000Ms", overBudgetTurns).put("wallSeconds", (System.nanoTime() - started) / 1_000_000_000.0)
                    .put("result", rawResult);
            Files.writeString(directory.resolve("summary.json"), summary.toString(2));
            Files.writeString(directory.resolve("scores.json"), scoreHistory.toString(2));
            Files.writeString(directory.resolve("submissions.json"), submissions.toString(2));
            Files.writeString(directory.resolve("integrity-errors.json"), integrityErrors.toString(2));
            Files.writeString(directory.resolve("attachment-errors.json"), attachmentErrors.toString(2));
            Files.writeString(directory.resolve("strategy-metrics.json"), strategyMetrics.toString(2));
            return summary;
        } finally { if (external != null) external.close(); }
    }

    private static Point turtleTarget(Player p, MapTopology topology) throws Exception {
        if (p.agent instanceof MukkiAgent worker) return worker.turtleTarget() == null ? null : topology.key(worker.turtleTarget().add(p.origin));
        var field = TurtleAnt.class.getDeclaredField("dispenser");
        field.setAccessible(true);
        Point privatePoint = (Point) field.get(p.agent);
        return privatePoint == null ? null : topology.key(privatePoint.add(p.origin));
    }
    private static boolean nearby(List<Player> players, Player turtle, Map<String, Point> positions,
                                  MapTopology truth, boolean friendly) {
        return players.stream().anyMatch(p -> p != turtle && p.ours == friendly
                && truth.distance(positions.get(p.identity), positions.get(turtle.identity)) <= 3);
    }
    private static Point key(Point point, MapTopology topology) { return topology.key(point); }
    private static Point point(Object entity) throws Exception {
        Position position = (Position) call(entity, "getPosition");
        return new Point(position.x, position.y);
    }
    private static Direction direction(String value) {
        return Arrays.stream(Direction.values()).filter(d -> d.name.equals(value)).findFirst().orElseThrow();
    }
    private static void increment(JSONObject object, String key) { object.put(key, object.optInt(key) + 1); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static String canonical(Object value) {
        if (value instanceof JSONObject object) {
            List<String> fields = new ArrayList<>();
            new TreeSet<>(object.keySet()).forEach(k -> fields.add(JSONObject.quote(k) + ":" + canonical(object.get(k))));
            return "{" + String.join(",", fields) + "}";
        }
        if (value instanceof JSONArray array) {
            List<String> items = new ArrayList<>();
            array.forEach(item -> items.add(canonical(item)));
            if (!array.isEmpty() && (array.get(0) instanceof JSONObject || array.get(0) instanceof JSONArray)) Collections.sort(items);
            return "[" + String.join(",", items) + "]";
        }
        return JSONObject.valueToString(value);
    }
    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("benchmark", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }

    /** Minimal MASSim wire server. Runs the original MMD scheduler and agent clients. */
    private static final class MmdClient implements AutoCloseable {
        private final ServerSocket server;
        private final Process process;
        private final String side;
        private final Map<String, Socket> sockets = new TreeMap<>();
        private long requestedAt;
        MmdClient(Path directory, String side, long seed) throws Exception {
            this.side = side;
            server = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
            server.setSoTimeout(30000);
            String python = System.getProperty("benchmark.python", "javaagents/target/opponents/.venv/Scripts/python.exe");
            String checkout = System.getProperty("benchmark.mmd", "javaagents/target/opponents/mapc2022-MMD");
            ProcessBuilder builder = new ProcessBuilder(python, "-u", "scripts/run-mmd-opponent.py", checkout,
                    Long.toString(seed), "--host", "127.0.0.1", "--port", Integer.toString(server.getLocalPort()), "--team", side, "--pw", "1");
            builder.environment().put("PYTHONHASHSEED", Long.toString(Math.floorMod(seed, 4294967295L)));
            builder.redirectErrorStream(true).redirectOutput(directory.resolve("mmd.log").toFile());
            process = builder.start();
        }
        void connect(Map<?, ?> starts, Map<?, ?> requests) throws Exception {
            for (int i = 0; i < TEAM_SIZE; i++) {
                Socket socket = server.accept();
                socket.setTcpNoDelay(true); socket.setSoTimeout(30000);
                String identity = read(socket).getJSONObject("content").getString("user");
                require(identity.startsWith("agent" + side) && starts.containsKey(identity) && !sockets.containsKey(identity), "Invalid MMD identity");
                sockets.put(identity, socket);
                send(socket, new JSONObject().put("type", "auth-response").put("content", new JSONObject().put("result", "ok")));
                send(socket, ((SimStartMessage) starts.get(identity)).toJson());
                send(socket, ((RequestActionMessage) requests.get(identity)).toJson());
            }
            requestedAt = System.nanoTime();
        }
        void sendRequests(Map<?, ?> requests) throws Exception {
            requestedAt = System.nanoTime();
            for (var entry : sockets.entrySet()) send(entry.getValue(), ((RequestActionMessage) requests.get(entry.getKey())).toJson());
        }
        long readActions(int step, Map<String, ActionMessage> actions) throws Exception {
            for (var entry : sockets.entrySet()) {
                JSONObject message = read(entry.getValue());
                require(message.getString("type").equals("action"), "MMD must send an action");
                JSONObject content = message.getJSONObject("content");
                require(content.getLong("id") == step, "MMD answered a stale action request");
                actions.put(entry.getKey(), new ActionMessage(content));
            }
            return (System.nanoTime() - requestedAt) / 1_000_000;
        }
        private static JSONObject read(Socket socket) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            InputStream input = socket.getInputStream();
            int value;
            while ((value = input.read()) > 0) {
                bytes.write(value);
                if (bytes.size() > 1_000_000) throw new IOException("Oversized MMD message");
            }
            if (value < 0) throw new EOFException("MMD disconnected; see mmd.log");
            return new JSONObject(bytes.toString(StandardCharsets.UTF_8));
        }
        private static void send(Socket socket, JSONObject message) throws IOException {
            OutputStream output = socket.getOutputStream();
            output.write(message.toString().getBytes(StandardCharsets.UTF_8)); output.write(0); output.flush();
        }
        @Override public void close() {
            for (Socket socket : sockets.values()) try { socket.close(); } catch (IOException ignored) {}
            try { server.close(); } catch (IOException ignored) {}
            process.destroyForcibly();
        }
    }
}
