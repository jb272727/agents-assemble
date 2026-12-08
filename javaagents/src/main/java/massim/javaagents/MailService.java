package massim.javaagents;

import eis.iilang.Percept;
import massim.javaagents.agents.Agent;
import massim.javaagents.agents.MapSyncManager;
import massim.javaagents.agents.TurtleTeam;

import java.util.HashMap;
import java.util.Map;

/**
 * A simple register for agents that forwards messages.
 */
public class MailService {

    private final Map<String, Agent> register = new HashMap<>();
    private final MapSyncManager maps = new MapSyncManager();
    private final TurtleTeam turtles = new TurtleTeam(maps);

    public MapSyncManager maps() { return maps; }
    public TurtleTeam turtles() { return turtles; }

    /**
     * Registers an agent with this mail service. The agent will now receive messages.
     * @param agent the agent to register
     * @param team configured faction; discovery establishes the smaller map teams
     */
    void registerAgent(Agent agent, String team){
        maps.register(agent, team);
        register.put(agent.getName(), agent);
    }

    /**
     * Adds a message to this mailbox.
     * @param message the message to add
     * @param to the receiving agent
     * @param from the agent sending the message
     */
    public void sendMessage(Percept message, String to, String from){
        if (!maps.sameTeam(from, to)) return;
        Agent recipient = register.get(to);

        if (recipient != null) recipient.handleMessage(message, from);
    }

    public boolean sameTeam(String first, String second) {
        return maps.sameTeam(first, second);
    }

    /**
     * Sends a message only to the sender's verified map team (except the sender).
     * @param message the message to broadcast
     * @param sender the sending agent
     */
    public void broadcast(Percept message, String sender) {
        maps.teamMembers(sender).stream()
                .filter(ag -> !ag.equals(sender))
                .forEach(ag -> sendMessage(message, ag, sender));
    }
}
