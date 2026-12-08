package massim.javaagents;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import massim.eismassim.EnvironmentInterface;
import massim.protocol.messages.StatusResponseMessage;
import org.json.*;

/** Status discovery must create controllers as well as connections, without contacting a real server. */
public final class SchedulerRosterTest {
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        Path directory = Files.createTempDirectory("massim-roster-");
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            server.setSoTimeout(5000);
            FutureTask<Void> response = new FutureTask<>(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    ByteArrayOutputStream request = new ByteArrayOutputStream();
                    for (int b; (b = socket.getInputStream().read()) != 0;) {
                        if (b < 0) throw new EOFException(); request.write(b);
                    }
                    check(new JSONObject(request.toString(StandardCharsets.UTF_8)).getString("type").equals("status-request"), "Status request");
                    byte[] bytes = new StatusResponseMessage(System.currentTimeMillis(), new String[]{"MG"},
                            new Integer[]{10, 40, 10}, 0).toJson().toString().getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(bytes); socket.getOutputStream().write(0); socket.getOutputStream().flush();
                }
                return null;
            });
            Thread responder = new Thread(response); responder.setDaemon(true); responder.start();
            JSONObject eis = new JSONObject().put("host", "127.0.0.1").put("port", server.getLocalPort())
                    .put("scheduling", false).put("notifications", false).put("queued", false)
                    .put("entities", new JSONArray()).put("multi-entities", new JSONArray().put(new JSONObject()
                            .put("name-prefix", "connectionMG").put("username-prefix", "agentMG").put("password", "unused-for-status-test")
                            .put("count", -1).put("start-index", 1).put("print-json", false).put("print-iilang", false)));
            Path eisPath = directory.resolve("eismassimconfig.json");
            Files.writeString(eisPath, eis.toString());
            JSONObject authoritative = new JSONObject(Files.readString(Path.of("javaagents/conf/MukkiAgents/javaagentsconfig.json")));
            JSONObject connectionConfig = new JSONObject(Files.readString(Path.of("javaagents/conf/MukkiAgents/eismassimconfig.json")));
            check(authoritative.getJSONArray("agents").getJSONObject(0).getInt("count") == -1
                    && connectionConfig.getJSONArray("multi-entities").getJSONObject(0).getInt("count") == -1,
                    "Both authoritative configuration layers must enable discovery");
            Files.writeString(directory.resolve("javaagentsconfig.json"), config(-1, 1)
                    .put("turtle-policy", authoritative.getJSONObject("turtle-policy")).toString());
            FutureTask<EnvironmentInterface> setup = new FutureTask<>(() -> new EnvironmentInterface(eisPath.toString()));
            Thread connector = new Thread(setup); connector.setDaemon(true); connector.start();
            EnvironmentInterface environment = setup.get(5, TimeUnit.SECONDS);
            response.get(5, TimeUnit.SECONDS);
            check(environment.getEntities().size() == 40, "Status maximum must create 40 connections");
            Scheduler scheduler = new Scheduler(directory.toString());
            List<Scheduler.AgentConf> resolved = scheduler.resolveAgents(environment.getEntities());
            check(resolved.size() == 40 && resolved.get(9).entity().equals("connectionMG10")
                    && resolved.get(39).name().equals("MG40"), "Numeric ordering and matching controllers");
            scheduler.setEnvironment(environment);
            var budget = Class.forName("massim.javaagents.agents.LocalMap").getDeclaredField("SEARCH_NODES_PER_TURN"); budget.setAccessible(true);
            check(budget.getInt(null) == authoritative.getJSONObject("turtle-policy").getInt("search-nodes-per-turn"),
                    "Scheduler must load the configured work allowance before the first map is initialized");
            var field = Scheduler.class.getDeclaredField("agents"); field.setAccessible(true);
            check(((Map<?, ?>) field.get(scheduler)).size() == 40, "Every discovered connection needs a controller");
            Files.writeString(directory.resolve("javaagentsconfig.json"), config(2, 5).toString());
            Scheduler fixed = new Scheduler(directory.toString());
            check(fixed.resolveAgents(Set.of("connectionMG5", "connectionMG6")).size() == 2, "Fixed-count compatibility");
            expectFailure(() -> fixed.resolveAgents(Set.of("connectionMG5")), "Missing fixed entity");
            Files.writeString(directory.resolve("javaagentsconfig.json"), config(-1, 5).toString());
            Scheduler automatic = new Scheduler(directory.toString());
            check(automatic.resolveAgents(Set.of("status", "connectionMG4", "connectionMG5", "connectionMG12", "connectionMG05", "connectionMGbad"))
                    .stream().map(Scheduler.AgentConf::name).toList().equals(List.of("MG5", "MG12")), "Prefixes, start index and status entities");
            expectFailure(() -> automatic.resolveAgents(Set.of("status")), "Empty automatic roster");
        } finally {
            System.setOut(output);
            Files.deleteIfExists(directory.resolve("eismassimconfig.json"));
            Files.deleteIfExists(directory.resolve("javaagentsconfig.json"));
            Files.deleteIfExists(directory);
        }
        output.println("Scheduler roster checks passed: real local status query, 40 controllers, numeric identities, fixed counts and missing-entity rejection.");
    }

    private static JSONObject config(int count, int start) {
        return new JSONObject().put("agents", new JSONArray().put(new JSONObject().put("count", count).put("start-index", start)
                .put("agent-prefix", "MG").put("entity-prefix", "connectionMG").put("team", "MG").put("class", "MukkiAgent")));
    }
    private static void expectFailure(Runnable action, String message) {
        try { action.run(); throw new AssertionError(message); } catch (IllegalArgumentException expected) { }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
