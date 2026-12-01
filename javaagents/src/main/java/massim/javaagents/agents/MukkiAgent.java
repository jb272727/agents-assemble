package massim.javaagents.agents;

import eis.iilang.*;
import massim.javaagents.MailService;

import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Random-walking starting point for our task-solving agent.
 */
public class MukkiAgent extends Agent {

    private static final String[] DIRECTIONS = {"n", "s", "e", "w"};
    private final Random random = new Random();
    private int lastID = -1;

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
        System.out.println("Running choose action!");
        List<Percept> percepts = getPercepts();
        for (Percept percept : percepts) {
            if (percept.getName().equals("actionID")) {
                Parameter param = percept.getParameters().get(0);
                if (param instanceof Numeral) {
                    int id = ((Numeral) param).getValue().intValue();
                    if (id > lastID) {
                        lastID = id;
                        String randomDir = DIRECTIONS[ThreadLocalRandom.current().nextInt(DIRECTIONS.length)];
                        return new Action("move", new Identifier(randomDir));
                    }
                }
            }
        }
        return null;
    }


    private Action chooseAction() {
        String dir = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
        return new Action("move", new Identifier(dir));
    }
}
