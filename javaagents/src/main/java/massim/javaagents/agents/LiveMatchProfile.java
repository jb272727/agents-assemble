package massim.javaagents.agents;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import static massim.javaagents.agents.LocalMap.*;

/** One agent's evidence in one simulation. Unknown generator settings remain unknown. */
final class LiveMatchProfile {
    final String simulation;
    private int teamSize, totalSteps = -1, step = -1;
    private int lastHazard = -1, lastDisabled = -1, largestTaskSeen;
    private final Set<String> blockTypes = new TreeSet<>();
    private Map<String, Integer> sources = Map.of();
    private MapSyncManager.Dimensions dimensions = new MapSyncManager.Dimensions(0, 0, false, false);
    private Observation observation;

    LiveMatchProfile(String simulation) { this.simulation = simulation; }

    void observe(Observation observation, LocalMap map, MapSyncManager.Dimensions dimensions) {
        if (observation.step < step) return;
        this.observation = observation;
        step = observation.step;
        if (observation.teamSize > 0) teamSize = observation.teamSize;
        if (observation.totalSteps > 0) totalSteps = observation.totalSteps;
        if (observation.deactivated) lastDisabled = step;
        if (observation.things.stream().anyMatch(t -> t.type().equals("marker"))) lastHazard = step;
        Map<String, Integer> discovered = new TreeMap<>();
        for (Point source : map.dispensers()) {
            String type = map.dispenserType(source);
            if (type != null) discovered.merge(type, 1, Integer::sum);
        }
        blockTypes.addAll(discovered.keySet());
        observation.things.stream().filter(t -> t.type().equals("block") || t.type().equals("dispenser"))
                .map(Observation.Thing::details).filter(t -> !t.isEmpty()).forEach(blockTypes::add);
        for (Observation.Task task : observation.tasks) {
            largestTaskSeen = Math.max(largestTaskSeen, task.requirements().size());
            task.requirements().forEach(r -> blockTypes.add(r.blockType()));
        }
        sources = Map.copyOf(discovered);
        this.dimensions = dimensions;
    }

    int teamSize() { return teamSize; }
    Observation observation() { return observation; }
    int remainingTurns() { return totalSteps > 0 ? Math.max(0, totalSteps - step) : -1; }
    boolean recentHazard(int age) { return lastHazard >= 0 && step - lastHazard <= age; }
    boolean recentDeactivation(int age) { return lastDisabled >= 0 && step - lastDisabled <= age; }

    JSONObject describe() {
        return new JSONObject().put("teamSize", teamSize).put("totalSteps", totalSteps).put("step", step)
                .put("remainingTurns", remainingTurns()).put("observedBlockTypes", new JSONArray(blockTypes))
                .put("largestObservedTask", largestTaskSeen).put("discoveredSourcesByType", new JSONObject(sources))
                .put("dispenserCountExact", false).put("eventProbability", JSONObject.NULL)
                .put("width", dimensions.widthExact() ? dimensions.xPeriod() : JSONObject.NULL)
                .put("height", dimensions.heightExact() ? dimensions.yPeriod() : JSONObject.NULL)
                .put("lastVisibleHazard", lastHazard).put("lastDeactivated", lastDisabled);
    }
}
