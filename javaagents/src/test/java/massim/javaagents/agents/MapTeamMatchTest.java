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

/** Standard cave/roles/tasks/events with ten workers; verifies transforms against hidden engine truth. */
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
        Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, 17L);
        JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                .getJSONArray("match").getJSONObject(0);
        config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
        config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json"))));
        config.put("entities", new JSONObject().put("standard", 10));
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
            Agent agent = new MukkiAgent("MG" + (i + 1), mail);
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
        for (int step = 0; step < steps; step++) {
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            for (int i = 0; i < agents.size(); i++) {
                String identity = "server-identity-" + i;
                RequestActionMessage snapshot = (RequestActionMessage) snapshots.get(identity);
                snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                List<Percept> percepts = new ArrayList<>(bridge.initial((SimStartMessage) starts.get(identity)));
                percepts.add(new Percept("simStart"));
                percepts.addAll(bridge.snapshot(new StepPercept(snapshot.makeContent())));
                score = new Observation(percepts).score;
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
            for (int i = 0; i < agents.size(); i++) {
                Action action = agents.get(i).step();
                check(action != null, "Every worker must keep answering action requests");
                actions.put("server-identity-" + i, new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content")));
            }
            maximumTurnNanos = Math.max(maximumTurnNanos, System.nanoTime() - start);
            call(simulation, "step", step, actions);
        }
        check(largestTeam > 1, "The standard match must exercise automatic encounters");
        return "Ten-worker engine match passed: " + steps + " steps; largest map team=" + largestTeam
                + "; inferred axes=" + (learnedHorizontal ? "x" : "") + (learnedVertical ? "y" : "")
                + "; maximum all-agent preparation/planning=" + maximumTurnNanos / 1_000_000 + " ms; final observed score=" + score + ".";
    }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }
}
