package massim.javaagents.agents;

import eis.iilang.Action;
import eis.iilang.Numeral;
import eis.iilang.Percept;
import massim.javaagents.MailService;

/**
 * Editable starting point for our task-solving agent.
 * Currently acknowledges each action request with skip; it does not score yet.
 */
public class StarterAgent extends Agent {

    private Integer lastActionId;

    public StarterAgent(String name, MailService mailbox) {
        super(name, mailbox);
        say("StarterAgent loaded; scoring behavior is not implemented yet.");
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
        for (Percept percept : getPercepts()) {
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
        // TODO: perceive -> find a role zone -> adopt worker -> solve one-block tasks.
        return new Action("skip");
    }
}
