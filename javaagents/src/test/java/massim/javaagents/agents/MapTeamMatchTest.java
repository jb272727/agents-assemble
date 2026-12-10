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
import static massim.javaagents.agents.LocalMap.Point;
import static massim.javaagents.agents.MapTeamTest.check;
import static massim.javaagents.agents.TurtleAgentTest.call;

/** Ten-worker standard or forced-size matches; verifies transforms against hidden engine truth. */
public final class MapTeamMatchTest {
    public static void main(String[] args) throws Exception {
        int steps = args.length == 0 ? 400 : Integer.parseInt(args[0]);
        PrintStream output = System.out;
        String result;
        try {
            if (!Boolean.getBoolean("map.tests.verbose")) System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            result = run(steps);
        } finally { System.setOut(output); }
        System.out.println(result);
    }

    private static String run(int steps) throws Exception {
        long seed = Long.getLong("map.tests.seed", 17L);
        int taskSize = Integer.getInteger("map.tests.taskSize", 0);
        check(taskSize >= 0 && taskSize <= 8, "Forced task size must be between 1 and 8, or zero for the standard profile");
        Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, seed);
        JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                .getJSONArray("match").getJSONObject(0);
        config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
        config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json"))));
        config.put("entities", new JSONObject().put("standard", 10));
        config.put("randomSeed", seed).put("steps", steps);
        if (taskSize > 0) config.getJSONObject("tasks").put("size", new JSONArray(List.of(taskSize, taskSize)));
        Metrics metrics = new Metrics();
        Object team = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("MG");
        for (int i = 0; i < 10; i++) call(team, "addAgent", "server-identity-" + i, "");
        Object simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
        Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", steps, config, Set.of(team));
        Object state = call(simulation, "getState"), grid = call(state, "grid");
        MapTopology truth = new MapTopology(config.getJSONObject("grid").getInt("width"), config.getJSONObject("grid").getInt("height"));
        MailService mail = new MailService();
        List<Agent> agents = new ArrayList<>();
        List<Object> entities = new ArrayList<>();
        List<Point> origins = new ArrayList<>();
        List<List<Percept>> previous = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Agent agent = new MatchWorker("MG" + (i + 1), mail, metrics);
            MapTeamTest.register(mail, agent, "configured-faction");
            agents.add(agent);
            Object entity = call(call(grid, "entities"), "getByName", "server-identity-" + i);
            entities.add(entity);
            Position origin = (Position) call(entity, "getPosition");
            origins.add(new Point(origin.x, origin.y));
            previous.add(List.of());
        }
        Bridge bridge = new Bridge();
        long maximumTurnNanos = 0;
        int largestTeam = 1;
        boolean learnedHorizontal = false, learnedVertical = false;
        long score = 0;
        int soloSubmissions = 0, assemblySubmissions = 0;
        Map<Integer, Integer> submissionsBySize = new TreeMap<>();
        Map<String, String> taskTimeline = new LinkedHashMap<>();
        List<JSONObject> submissions = new ArrayList<>();
        int successfulConnects = 0;
        for (int step = 0; step < steps; step++) {
            metrics.step = step;
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            Map<String, Integer> taskSizes = new HashMap<>();
            for (int i = 0; i < agents.size(); i++) {
                String identity = "server-identity-" + i;
                RequestActionMessage snapshot = (RequestActionMessage) snapshots.get(identity);
                snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                List<Percept> percepts = new ArrayList<>(bridge.initial((SimStartMessage) starts.get(identity)));
                percepts.add(new Percept("simStart"));
                percepts.addAll(bridge.snapshot(new StepPercept(snapshot.makeContent())));
                Observation observation = new Observation(percepts);
                score = observation.score;
                if (i == 0) {
                    for (Observation.Task task : observation.tasks) {
                        taskSizes.put(task.name(), task.requirements().size());
                        metrics.taskSizes.put(task.name(), task.requirements().size());
                        if (!taskTimeline.containsKey(task.name())) taskTimeline.put(task.name(), "step=" + step
                                + " blocks=" + task.requirements().size() + " deadline=" + task.deadline());
                    }
                }
                agents.get(i).setPercepts(percepts, previous.get(i));
                previous.set(i, percepts);
            }
            long start = System.nanoTime();
            agents.forEach(Agent::prepareStep);
            for (int receiver = 0; receiver < agents.size(); receiver++) {
                Agent agent = agents.get(receiver);
                MapSyncManager.Dimensions dimensions = agent.mapDimensions();
                check(dimensions.xPeriod() == 0 || dimensions.xPeriod() % truth.xPeriod() == 0,
                        "An inferred horizontal alias must be a real world period");
                check(dimensions.yPeriod() == 0 || dimensions.yPeriod() % truth.yPeriod() == 0,
                        "An inferred vertical alias must be a real world period");
                check(!dimensions.widthExact() || dimensions.xPeriod() == truth.xPeriod(), "A certified width must equal the real width");
                check(!dimensions.heightExact() || dimensions.yPeriod() == truth.yPeriod(), "A certified height must equal the real height");
                learnedHorizontal |= dimensions.xPeriod() != 0;
                learnedVertical |= dimensions.yPeriod() != 0;
                largestTeam = Math.max(largestTeam, agent.mapTeamMembers().size());
                for (MapSyncManager.Peer peer : agent.mapPeers(0)) {
                    int index = Integer.parseInt(peer.name().substring(2)) - 1;
                    Position actual = (Position) call(entities.get(index), "getPosition");
                    Point expected = new Point(actual.x, actual.y).subtract(origins.get(receiver));
                    check(truth.key(peer.position()).equals(truth.key(expected)),
                            "Invalid merged transform at step " + step + ": " + agent.getName() + " -> " + peer.name()
                                    + "; reported=" + peer.position() + ", expected=" + expected);
                }
            }
            Map<String, ActionMessage> actions = new HashMap<>();
            List<Action> chosen = new ArrayList<>();
            for (int i = 0; i < agents.size(); i++) {
                Action action = agents.get(i).step();
                check(action != null, "Every worker must keep answering action requests");
                chosen.add(action);
                actions.put("server-identity-" + i, new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content")));
            }
            maximumTurnNanos = Math.max(maximumTurnNanos, System.nanoTime() - start);
            call(simulation, "step", step, actions);
            for (int i = 0; i < agents.size(); i++) {
                Action action = chosen.get(i);
                boolean success = call(entities.get(i), "getLastActionResult").equals("success");
                if (success && action.getName().equals("connect")) successfulConnects++;
                if (action.getName().equals("submit") && success) {
                    int size = taskSizes.getOrDefault(Observation.value(action.getParameters().get(0)), 0);
                    check(size > 0 && (taskSize == 0 || size == taskSize), "A submission must match an offered task of the configured size");
                    submissionsBySize.merge(size, 1, Integer::sum);
                    submissions.add(new JSONObject().put("step", step).put("agent", agents.get(i).getName())
                            .put("task", Observation.value(action.getParameters().get(0))).put("blocks", size));
                    if (size > 1) assemblySubmissions++;
                    else soloSubmissions++;
                }
            }
        }
        check(largestTeam > 1, "The standard match must exercise automatic encounters");
        long finalScore = ((JSONObject) call(simulation, "getResult")).getJSONObject("MG").getLong("score");
        String result = "Ten-worker engine match passed: " + steps + " steps; largest map team=" + largestTeam
                + "; inferred axes=" + (learnedHorizontal ? "x" : "") + (learnedVertical ? "y" : "")
                + "; maximum all-agent preparation/planning=" + maximumTurnNanos / 1_000_000 + " ms; final observed score=" + score
                + "; submissions=" + soloSubmissions + " solo, " + assemblySubmissions + " multi-block"
                + "; submissions by block count=" + submissionsBySize + "."
                + (Boolean.getBoolean("map.tests.taskTimeline") ? " Task first appearances=" + taskTimeline : "");
        String outputDirectory = System.getProperty("map.tests.output");
        if (outputDirectory != null) {
            Path directory = Path.of(outputDirectory);
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("config.json"), config.toString(2));
            JSONObject summary = new JSONObject().put("seed", seed).put("steps", steps).put("forcedTaskSize", taskSize)
                    .put("score", finalScore).put("submissionsBySize", new JSONObject(submissionsBySize))
                    .put("submissions", submissions).put("largestMapTeam", largestTeam)
                    .put("maximumPlanningMilliseconds", maximumTurnNanos / 1_000_000)
                    .put("builderAttempts", metrics.builderAttempts).put("builderFinishes", new JSONObject(metrics.finishes))
                    .put("successfulConnectActions", successfulConnects).put("taskFirstAppearances", new JSONObject(taskTimeline))
                    .put("result", result);
            JSONArray strategyMetrics = new JSONArray();
            for (Agent agent : agents) if (agent instanceof MukkiAgent worker)
                strategyMetrics.put(new JSONObject().put("agent", agent.getName()).put("counters", new JSONObject(worker.strategyMetrics())));
            summary.put("strategyMetrics", strategyMetrics);
            Files.writeString(directory.resolve("summary.json"), summary.toString(2));
            Files.writeString(directory.resolve("assembly-events.json"), new JSONArray(metrics.events).toString(2));
        }
        return result;
    }

    /** Capture concise behavior events without slow full-turn logging changing the planning budget. */
    private static final class Metrics {
        int step, builderAttempts;
        final Map<String, Integer> taskSizes = new HashMap<>(), finishes = new TreeMap<>();
        final List<JSONObject> events = new ArrayList<>();
        void record(String agent, String message) {
            if (message.startsWith("strategy-event ")) {
                events.add(new JSONObject().put("step", step).put("agent", agent).put("message", message));
                if (message.contains(" event=proposals ")) builderAttempts++;
                int reason = message.indexOf(" reason=");
                if (message.contains(" event=cancel.builder ") && reason >= 0)
                    finishes.merge(message.substring(reason + 8).split(" retainedBlocks=", 2)[0], 1, Integer::sum);
                if (message.contains(" event=completedBuilds ")) finishes.merge("complete", 1, Integer::sum);
                return;
            }
            if (!message.startsWith("assembly=")) return;
            JSONObject event = new JSONObject().put("step", step).put("agent", agent).put("message", message);
            int start = message.indexOf(" builder task=");
            if (start >= 0) {
                builderAttempts++;
                String task = message.substring(start + " builder task=".length()).split(" ", 2)[0];
                event.put("blocks", taskSizes.getOrDefault(task, 0));
            }
            int finish = message.indexOf(" finish reason=");
            if (finish >= 0) finishes.merge(message.substring(finish + " finish reason=".length()), 1, Integer::sum);
            events.add(event);
        }
    }

    private static final class MatchWorker extends MukkiAgent {
        private final Metrics metrics;
        MatchWorker(String name, MailService mail, Metrics metrics) { super(name, mail); this.metrics = metrics; }
        @Override void say(String message) {
            if (metrics != null) metrics.record(getName(), message);
            super.say(message);
        }
    }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }
}
