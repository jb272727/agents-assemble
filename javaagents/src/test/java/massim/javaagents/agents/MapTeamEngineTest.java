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

/** Real EIS snapshots and real worker/turtle action reconciliation, without sockets. */
public final class MapTeamEngineTest {
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        try {
            if (!Boolean.getBoolean("map.tests.verbose")) System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            workersAndTurtleShareRealSnapshots();
        } finally { System.setOut(output); }
        System.out.println("Real-engine worker/turtle map discovery and movement checks passed.");
    }

    private static void workersAndTurtleShareRealSnapshots() throws Exception {
        Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, 17L);
        JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                .getJSONArray("match").getJSONObject(0);
        config.put("roles", new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json"))));
        config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json"))));
        config.getJSONObject("regulation").put("chance", 0);
        config.put("grid", new JSONObject().put("width", 100).put("height", 60).put("instructions", new JSONArray())
                .put("goals", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]")).put("moveProbability", 0))
                .put("roleZones", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]"))));
        config.put("dispensers", new JSONArray("[0,0]"));
        config.put("entities", new JSONObject().put("standard", 4));
        config.put("randomFail", 0);
        config.getJSONObject("tasks").put("concurrent", 0);
        config.getJSONObject("events").put("chance", 0);
        Object team = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("Blue");
        String[] identities = {"server-alpha", "server-beta", "server-gamma", "server-delta"};
        for (String name : identities) call(team, "addAgent", name, "");
        Object simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
        Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", 100, config, Set.of(team));
        Object grid = call(call(simulation, "getState"), "grid");
        Point[] origins = {new Point(10, 10), new Point(13, 11), new Point(50, 10), new Point(50, 13)};
        Object[] entities = new Object[4];
        for (int i = 0; i < 4; i++) {
            entities[i] = call(call(grid, "entities"), "getByName", identities[i]);
            call(grid, "moveWithoutAttachments", entities[i], Position.of(origins[i].x(), origins[i].y()));
        }
        Object role = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
        call(grid, "addZone", role, Position.of(17, 10), 1);
        call(grid, "addZone", role, Position.of(50, 18), 1);
        call(call(grid, "dispensers"), "create", Position.of(17, 11), "b0");
        MailService mail = new MailService();
        Agent[] agents = {new MukkiAgent("MG1", mail), new MukkiAgent("MG2", mail),
                new MukkiAgent("MG3", mail), new TurtleAntic2("MG4", mail)};
        for (Agent agent : agents) MapTeamTest.register(mail, agent, "configured-faction");
        Bridge bridge = new Bridge();
        List<List<Percept>> previous = new ArrayList<>();
        for (int i = 0; i < agents.length; i++) previous.add(List.of());
        for (int step = 0; step < 8; step++) {
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            for (int i = 0; i < agents.length; i++) {
                RequestActionMessage snapshot = (RequestActionMessage) snapshots.get(identities[i]);
                snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
                List<Percept> percepts = new ArrayList<>(bridge.initial((SimStartMessage) starts.get(identities[i])));
                percepts.add(new Percept("simStart"));
                percepts.addAll(bridge.snapshot(new StepPercept(snapshot.makeContent())));
                if (step == 0 && i == 0) check(new Observation(percepts).roleZones.isEmpty(), "The first worker must not see its remote role zone directly");
                agents[i].setPercepts(percepts, previous.get(i));
                previous.set(i, percepts);
            }
            // The production scheduler uses this same prepare-all / act-all ordering.
            for (Agent agent : agents) agent.prepareStep();
            check(agents[0].mapTeamMembers().equals(Set.of("MG1", "MG2")), "Real percepts must identify the first pair without client-name suffixes");
            check(agents[2].mapTeamMembers().equals(Set.of("MG3", "MG4")), "Workers and turtles must participate in the same discovery protocol");
            for (int receiver = 0; receiver < agents.length; receiver++) {
                for (MapSyncManager.Peer peer : agents[receiver].mapPeers(0)) {
                    int index = Integer.parseInt(peer.name().substring(2)) - 1;
                    Position actual = (Position) call(entities[index], "getPosition");
                    check(peer.position().equals(new Point(actual.x - origins[receiver].x(), actual.y - origins[receiver].y())),
                            "Merged private poses must follow confirmed engine movement for " + peer.name());
                }
            }
            Map<String, ActionMessage> actions = new HashMap<>();
            for (int i = 0; i < agents.length; i++) {
                Action action = agents[i].step();
                check(action != null && agents[i].step() == null, "Preparing maps must not duplicate or consume an action request");
                if (step == 0 && i == 0) check(action.toProlog().equals("move(e)"), "A worker must use its peer's remote role-zone map instead of its initial north exploration heading");
                actions.put(identities[i], new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content")));
            }
            call(simulation, "step", step, actions);
        }
    }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }
}
