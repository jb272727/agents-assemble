package massim.javaagents.agents;

import eis.iilang.Identifier;
import eis.iilang.Numeral;
import eis.iilang.Percept;

/** Mailbox protocol for requesting one shell block. No completion message is needed. */
public final class TurtleMessages {
    private TurtleMessages() {}

    /** x/y name a currently held block relative to the receiving turtle, e.g. (1,0) east. */
    public static Percept requestBlock(String token, int x, int y) {
        return new Percept("turtleRelease", new Identifier(token), new Numeral(x), new Numeral(y));
    }

    /** The location identifies its source frame, simulation, and observation step. */
    public static Percept dispenserHint(MapSyncManager.Location location, String type) {
        return new Percept("dispenserHint", new Identifier(location.simulation()), new Identifier(location.frame()),
                new Numeral(location.step()), new Numeral(location.point().x()), new Numeral(location.point().y()),
                new Identifier(type));
    }

    static Percept status(String token, String status, int x, int y, String type) {
        return new Percept("turtleBlockStatus", new Identifier(token), new Identifier(status),
                new Numeral(x), new Numeral(y), new Identifier(type));
    }
}
