package massim.javaagents;

import eis.AgentListener;
import eis.EnvironmentListener;
import eis.exceptions.ActException;
import eis.exceptions.AgentException;
import eis.exceptions.PerceiveException;
import eis.exceptions.RelationException;
import eis.iilang.EnvironmentState;
import eis.iilang.Percept;
import massim.eismassim.EnvironmentInterface;
import massim.javaagents.agents.Agent;
import massim.javaagents.agents.BasicAgent;
import massim.javaagents.agents.MukkiAgent;
import massim.javaagents.agents.TurtleAnt;
import massim.javaagents.agents.TurtleAntic;
import massim.javaagents.agents.TurtleAntic2;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * A scheduler for agent creation and execution.
 * EISMASSim scheduling needs to be enabled (via config), so that getAllPercepts()
 * blocks until new percepts are available!
 * (Also, queued and notifications should be disabled)
 */
public class Scheduler implements AgentListener, EnvironmentListener{

    /**
     * Holds configured agent data.
     */
    record AgentConf(String name, String entity, String team, String className, boolean automaticRoster) {}
    private record AgentBlock(int count, int startIndex, String agentPrefix, String entityPrefix, String team, String className) {}

    private EnvironmentInterface eis;
    private MailService mailService;
    private final List<AgentBlock> agentBlocks = new ArrayList<>();
    private Map<String, Agent> agents = new HashMap<>();
    private JSONObject turtlePolicy = new JSONObject();

    /**
     * Create a new scheduler based on the given configuration file
     * @param path path to a java agents configuration file
     */
    Scheduler(String path) {
        parseConfig(path);
    }

    /**
     * Parses the java agents config.
     * @param path the path to the config
     */
    private void parseConfig(String path) {
        try {
            var config = new JSONObject(new String(Files.readAllBytes(Paths.get(path, "javaagentsconfig.json"))));
            turtlePolicy = config.optJSONObject("turtle-policy", new JSONObject());
            int searchNodes = turtlePolicy.optInt("search-nodes-per-turn", -1);
            if (searchNodes == 0 || searchNodes < -1) throw new IllegalArgumentException("Search allowance must be positive or -1");
            if (searchNodes > 0 && System.getProperty("mukki.searchNodesPerTurn") == null)
                System.setProperty("mukki.searchNodesPerTurn", Integer.toString(searchNodes));
            var agents = config.optJSONArray("agents");
            if(agents != null){
                for (int i = 0; i < agents.length(); i++) {
                    var agentBlock = agents.getJSONObject(i);
                    var count = agentBlock.getInt("count");
                    var startIndex = agentBlock.getInt("start-index");
                    var agentPrefix = agentBlock.getString("agent-prefix");
                    var entityPrefix = agentBlock.getString("entity-prefix");
                    var team = agentBlock.getString("team");
                    var agentClass = agentBlock.getString("class");

                    if (count < -1 || startIndex < 0) throw new IllegalArgumentException("Invalid agent count or start index");
                    agentBlocks.add(new AgentBlock(count, startIndex, agentPrefix, entityPrefix, team, agentClass));
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** Resolve automatic blocks from EIS's status-discovered entities, without making another server query. */
    List<AgentConf> resolveAgents(Collection<String> entities) {
        List<AgentConf> result = new ArrayList<>();
        Set<String> names = new HashSet<>(), assigned = new HashSet<>();
        for (AgentBlock block : agentBlocks) {
            List<Integer> indices = new ArrayList<>();
            if (block.count == -1) {
                for (String entity : entities) {
                    if (!entity.startsWith(block.entityPrefix)) continue;
                    String suffix = entity.substring(block.entityPrefix.length());
                    if (!suffix.matches("[0-9]+")) continue;
                    try {
                        int index = Integer.parseInt(suffix);
                        if (index >= block.startIndex && entity.equals(block.entityPrefix + index)) indices.add(index);
                    } catch (NumberFormatException ignored) { }
                }
                Collections.sort(indices);
                if (indices.isEmpty()) throw new IllegalArgumentException("No discovered entities for " + block.entityPrefix);
            } else for (int offset = 0; offset < block.count; offset++) indices.add(Math.addExact(block.startIndex, offset));
            for (int index : indices) {
                AgentConf conf = new AgentConf(block.agentPrefix + index, block.entityPrefix + index,
                        block.team, block.className, block.count == -1);
                if (!entities.contains(conf.entity)) throw new IllegalArgumentException("Missing configured entity " + conf.entity);
                if (!names.add(conf.name) || !assigned.add(conf.entity)) throw new IllegalArgumentException("Duplicate agent/entity " + conf.name);
                result.add(conf);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Connects to an Environment Interface
     * @param ei the interface to connect to
     */
    void setEnvironment(EnvironmentInterface ei) {
        this.eis = ei;
        mailService = new MailService();
        mailService.turtles().configureDispenserUpperBound(turtlePolicy.optInt("dispenser-upper-bound", 12));
        mailService.turtles().configurePolicy(turtlePolicy);
        mailService.turtles().configureDamage(turtlePolicy.optInt("clear-adjacent-damage", 0), turtlePolicy.optInt("step-recharge", 0));
        for (AgentConf agentConf: resolveAgents(ei.getEntities())) {
            if (agentConf.automaticRoster) mailService.maps().allowVaryingRoster(agentConf.team);

            Agent agent = null;
            switch(agentConf.className){
                case "BasicAgent":
                    agent = new BasicAgent(agentConf.name, mailService);
                    break;
                case "MukkiAgent":
                    agent = new MukkiAgent(agentConf.name, mailService);
                    ((MukkiAgent) agent).dynamicTurtles(turtlePolicy.optBoolean("dynamic", true));
                    break;
                case "TurtleAnt":
                    agent = new TurtleAnt(agentConf.name, mailService);
                    break;
                case "TurtleAntic":
                    agent = new TurtleAntic(agentConf.name, mailService);
                    break;
                case "TurtleAntic2":
                    agent = new TurtleAntic2(agentConf.name, mailService);
                    break;
                // [add further types here]
                default:
                    System.out.println("Unknown agent type/class " + agentConf.className);
            }
            if(agent == null) continue;

            mailService.registerAgent(agent, agentConf.team);

            try {
                ei.registerAgent(agent.getName());
            } catch (AgentException e) {
                e.printStackTrace();
            }

            try {
                ei.associateEntity(agent.getName(), agentConf.entity);
                System.out.println("associated agent \"" + agent.getName() + "\" with entity \"" + agentConf.entity + "\"");
            } catch (RelationException e) {
                e.printStackTrace();
            }

            ei.attachAgentListener(agent.getName(), this);
            agents.put(agentConf.name, agent);
        }
        ei.attachEnvironmentListener(this);
    }

    /**
     * Steps all agents and relevant infrastructure.
     */
    void step() {
        // retrieve percepts for all agents
        List<Agent> newPerceptAgents = new ArrayList<>();
        agents.values().forEach(ag -> {
            try {
                var addList = new ArrayList<Percept>();
                var delList = new ArrayList<Percept>();
                eis.getPercepts(ag.getName()).values().forEach(pUpdate -> {
                    addList.addAll(pUpdate.getAddList());
                    delList.addAll(pUpdate.getDeleteList());
                });
                if (!addList.isEmpty() || !delList.isEmpty()) newPerceptAgents.add(ag);
                ag.setPercepts(addList, delList);
            } catch (PerceiveException ignored) { }
        });

        // Complete same-step discovery/map exchange before choosing any actions.
        mailService.maps().beginBatch();
        try { newPerceptAgents.forEach(Agent::prepareStep); }
        finally { mailService.maps().endBatch(); }

        // step all agents which have new percepts
        newPerceptAgents.forEach(agent -> {
            eis.iilang.Action action = agent.step();
            if (action != null) {
                try {
                    eis.performAction(agent.getName(), action);
                } catch (ActException e) {
                    System.out.println("Could not perform action " + action.getName() + " for " + agent.getName());
                }
            }
        });

        if(newPerceptAgents.size() == 0) try {
            Thread.sleep(100); // wait a bit in case no agents have been executed
        } catch (InterruptedException ignored) {}
    }

    @Override
    public void handlePercept(String agent, Percept percept) {
        agents.get(agent).handlePercept(percept);
    }

    @Override
    public void handleStateChange(EnvironmentState newState) {}

    @Override
    public void handleFreeEntity(String entity, Collection<String> agents) {}

    @Override
    public void handleDeletedEntity(String entity, Collection<String> agents) {}

    @Override
    public void handleNewEntity(String entity) {}
}
