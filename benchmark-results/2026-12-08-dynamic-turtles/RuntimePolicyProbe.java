import java.lang.reflect.*;
import massim.javaagents.agents.TurtlePolicy;
import org.json.JSONObject;

public class RuntimePolicyProbe {
    public static void main(String[] args) throws Exception {
        System.clearProperty("mukki.searchNodesPerTurn");
        Class<?> schedulerType = Class.forName("massim.javaagents.Scheduler");
        Constructor<?> constructor = schedulerType.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        Object scheduler = constructor.newInstance("javaagents/conf/MukkiAgents");
        Field policyField = schedulerType.getDeclaredField("turtlePolicy");
        policyField.setAccessible(true);
        TurtlePolicy policy = TurtlePolicy.fromJSON((JSONObject) policyField.get(scheduler));
        if (policy.maximumActive() != 1 || !policy.prepareConstructor()) throw new AssertionError("Candidate policy was not loaded");
        if (!policy.prioritizeScoring() || !policy.cleanSetup() || !policy.activityBasedRelease()
                || policy.minimumDispenserUpperBound() != 9 || policy.enemyObservations() != 3 || !policy.reuseBankStock())
            throw new AssertionError("Productive opportunity thresholds were not loaded");
        if (!"12000".equals(System.getProperty("mukki.searchNodesPerTurn"))) throw new AssertionError("Configured search allowance was not loaded");
        Class<?> mapType = Class.forName("massim.javaagents.agents.LocalMap");
        Field nodeField = mapType.getDeclaredField("SEARCH_NODES_PER_TURN");
        nodeField.setAccessible(true);
        if (nodeField.getInt(null) != 12000) throw new AssertionError("Map initialized before configuration");
        System.out.println("Runtime configuration passed: stock-aware-opportunities, cap=1, supply>=9, scoring protection, clear setup, activity-based release, retirement stock reuse, prepared constructor, 12000 shared search nodes per turn.");
    }
}
