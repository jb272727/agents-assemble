package massim.javaagents;

import eis.iilang.*;
import massim.javaagents.agents.MukkiAgent;

import java.util.List;

/** Teammates can independently attempt the same repeatable task as workers. */
public final class IndependentWorkerTest {
    public static void main(String[] args) {
        MailService mail = new MailService();
        MukkiAgent first = new MukkiAgent("Mukki1", mail);
        MukkiAgent second = new MukkiAgent("Mukki2", mail);
        mail.registerAgent(first, "MukkiGames");
        mail.registerAgent(second, "MukkiGames");
        List<Percept> percepts = List.of(
                new Percept("simStart"), new Percept("actionID", new Numeral(0)),
                new Percept("step", new Numeral(0)), new Percept("role", new Identifier("worker")),
                new Percept("role", new Identifier("worker"), new Numeral(5),
                        new ParameterList(new Identifier("move"), new Identifier("attach"),
                                new Identifier("request"), new Identifier("submit")),
                        new ParameterList(new Numeral(2), new Numeral(1), new Numeral(1), new Numeral(0)),
                        new Numeral(0.3), new Numeral(1)),
                new Percept("thing", new Numeral(1), new Numeral(0), new Identifier("dispenser"), new Identifier("b0")),
                new Percept("goalZone", new Numeral(0), new Numeral(0)),
                new Percept("task", new Identifier("task0"), new Numeral(100), new Numeral(10),
                        new ParameterList(new Function("req", new Numeral(0), new Numeral(1), new Identifier("b0")))));
        for (MukkiAgent agent : List.of(first, second)) {
            agent.setPercepts(percepts, List.of());
            Action action = agent.step();
            if (action == null || !action.toProlog().equals("request(e)")) {
                throw new AssertionError("Each worker must attempt task0 independently; got " + action);
            }
        }
        System.out.println("Independent worker task checks passed.");
    }
}
