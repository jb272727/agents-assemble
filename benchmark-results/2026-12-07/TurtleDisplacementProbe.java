package massim.javaagents.agents;

import eis.iilang.*;
import massim.protocol.data.Position;
import massim.protocol.messages.RequestActionMessage;
import massim.protocol.messages.scenario.StepPercept;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import static massim.javaagents.agents.TurtleAgentTest.call;

/** Diagnostic for friendly attachment moving a turtle outside its own action. */
public final class TurtleDisplacementProbe {
    static Object field(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
            catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        Class<?> fixture = Class.forName("massim.javaagents.agents.TurtleAgentTest$World");
        Constructor<?> constructor = fixture.getDeclaredConstructor(int.class, boolean.class);
        constructor.setAccessible(true);
        Object world = constructor.newInstance(2, true);
        Object entity = field(world, "entity"), grid = field(world, "grid"), state = field(world, "state");
        for (int i = 0; i < 20 && ((Set<?>) call(entity, "getAttachments")).isEmpty(); i++) call(world, "tick");
        Object block = ((Set<?>) call(entity, "getAttachments")).iterator().next();
        Position center = (Position) call(entity, "getPosition"), blockPosition = (Position) call(block, "getPosition");
        Position relative = blockPosition.relativeTo(center);
        Object hub = call(grid, "entities");
        Object customer = call(hub, "create", Position.of(center.x + 2 * relative.x, center.y + 2 * relative.y),
                "DiagnosticFriendly", "MG", call(hub, "getRole", "constructor"));
        String toward = relative.x == 1 ? "w" : relative.x == -1 ? "e" : relative.y == 1 ? "n" : "s";
        Object attached = call(state, "handleAttachAction", customer, toward);
        if (!attached.equals("success")) throw new AssertionError("Could not create friendly shared attachment: " + attached);
        Object moved = call(state, "handleMoveAction", customer, List.of("s"));
        if (!moved.equals("success")) throw new AssertionError("Friendly shared-attachment move failed: " + moved);
        Object simulation = field(world, "simulation");
        int step = (int) field(world, "step");
        RequestActionMessage snapshot = (RequestActionMessage) ((Map<?, ?>) call(simulation, "preStep", step)).get("Turtle");
        snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
        List<Percept> current = new ArrayList<>((List<Percept>) field(world, "initial"));
        current.add(new Percept("simStart"));
        current.addAll((Collection<Percept>) call(field(world, "bridge"), "snapshot", new StepPercept(snapshot.makeContent())));
        TurtleAnt turtle = (TurtleAnt) field(world, "agent");
        turtle.setPercepts(current, (List<Percept>) field(world, "previous"));
        turtle.prepareStep();
        Position actual = (Position) call(entity, "getPosition");
        LocalMap.Point expected = new LocalMap.Point(actual.x - 10, actual.y - 10);
        Object believed = field(turtle, "position");
        JSONObject result = new JSONObject().put("friendlyAttachResult", attached).put("friendlyMoveResult", moved)
                .put("turtleBelievedLocalPosition", believed.toString()).put("actualLocalPosition", expected.toString())
                .put("unexpectedDisplacementReproduced", !believed.equals(expected));
        System.setOut(output);
        System.out.println(result.toString(2));
        if (believed.equals(expected)) throw new AssertionError("The reported displacement was not reproduced");
    }
}
