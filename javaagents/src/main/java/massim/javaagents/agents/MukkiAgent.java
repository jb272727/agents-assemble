package massim.javaagents.agents;

import eis.iilang.Action;
import eis.iilang.Identifier;
import eis.iilang.Numeral;
import eis.iilang.Percept;
import massim.javaagents.MailService;

import java.util.Random;

/**
 * Random-walking starting point for our task-solving agent.
 */
public class MukkiAgent extends Agent {

    private static final String[] DIRECTIONS = {"n", "s", "e", "w"};
    private final Random random = new Random();
    private Integer lastActionId;

    public MukkiAgent(String name, MailService mailbox) {
        super(name, mailbox);
        say("MukkiAgent loaded; performing random walk.");
    }

    @Override
    public void handlePercept(Percept percept) {
        // The configuration uses polling; step() reads getPercepts().
    }

    @Override
    public void handleMessage(Percept message, String sender) {
        // Add teammate communication here when implementing coordination.
    }

    @Override
    public Action step() {
        var percepts = getPercepts();
        if (getName().endsWith("1")) {
            say("Percepts count: " + percepts.size() + " -> " + percepts);
        }
        for (Percept percept : percepts) {
            if (!percept.getName().equals("actionID")) continue;
            if (!(percept.getParameters().get(0) instanceof Numeral actionId)) continue;

            int currentId = actionId.getValue().intValue();
            if (lastActionId != null && currentId == lastActionId) return null;

            lastActionId = currentId;
            return chooseAction();
        }
        return null; // No action request has arrived yet.
    }

    private Action chooseAction() {
        String dir = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
        return new Action("move", new Identifier(dir));
    }
}
