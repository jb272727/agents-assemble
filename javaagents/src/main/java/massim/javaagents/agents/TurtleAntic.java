package massim.javaagents.agents;

import massim.javaagents.MailService;

/** Three-block turtle which moves its opening away from approaching enemies. */
public final class TurtleAntic extends TurtleAnt {
    public TurtleAntic(String name, MailService mailbox) {
        super(name, mailbox, 3);
    }
}
