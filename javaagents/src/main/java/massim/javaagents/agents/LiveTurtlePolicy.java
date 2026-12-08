package massim.javaagents.agents;

import org.json.JSONObject;

/** Staffing ceilings use public match facts; admission still proves a useful local opportunity. */
final class LiveTurtlePolicy {
    record Allocation(TurtlePolicy policy, int teamCap, int groupCap, int remainingTurns,
                      int minimumUsefulTurns, boolean live, boolean allowPromotion, String reason) {
        boolean enoughTime(int setupTurns) {
            return !live || setupTurns < Integer.MAX_VALUE
                    && (long) setupTurns + minimumUsefulTurns + 4 <= remainingTurns;
        }
        boolean demandLasts(Observation observation, String type, int setupTurns) {
            return !live || observation.tasks.stream().anyMatch(t -> t.requirements().stream()
                    .anyMatch(r -> r.blockType().equals(type))
                    && (long) observation.taskDeadline(t) - observation.step + 1 >= (long) setupTurns + minimumUsefulTurns);
        }
        JSONObject describe() {
            return new JSONObject().put("teamCap", teamCap).put("alignedGroupCap", groupCap)
                    .put("remainingTurns", remainingTurns).put("minimumUsefulTurns", minimumUsefulTurns)
                    .put("allowPromotion", allowPromotion).put("reason", reason)
                    .put("enemyObservations", policy.enemyObservations()).put("entryDistance", policy.entryDistance())
                    .put("maxSetupTurns", policy.maximumSetupTurns()).put("idleTurns", policy.idleTurns());
        }
    }

    final boolean enabled;
    private final int agentsPerTurtle, maximumActive, minimumUsefulTurns, hazardMemory, minimumEnergy;

    LiveTurtlePolicy(JSONObject json) {
        enabled = json.optBoolean("enabled", false);
        agentsPerTurtle = json.optInt("agents-per-turtle", 10);
        maximumActive = json.optInt("max-active", 4);
        minimumUsefulTurns = json.optInt("minimum-useful-turns", 24);
        hazardMemory = json.optInt("hazard-memory-turns", 12);
        minimumEnergy = json.optInt("minimum-energy", 50);
        if (agentsPerTurtle < 2 || maximumActive < 0 || maximumActive > 4 || minimumUsefulTurns < 10
                || hazardMemory < 0 || minimumEnergy < 0) throw new IllegalArgumentException("Invalid live turtle settings");
    }

    int maximumCap(int override) { return override >= 0 ? Math.min(maximumActive, override) : maximumActive; }

    Allocation allocate(LiveMatchProfile profile, Observation observation, TurtlePolicy base,
                        int alignedAlive, int override) {
        int teamCap = Math.min(maximumActive, profile.teamSize() / agentsPerTurtle);
        if (override >= 0) teamCap = Math.min(teamCap, override);
        int largestTask = observation.tasks.stream().mapToInt(t -> t.requirements().size()).max().orElse(1);
        int scoringReserve = Math.max(3, 2 * largestTask);
        boolean risk = profile.recentHazard(hazardMemory) || profile.recentDeactivation(hazardMemory);
        if (risk) teamCap = (teamCap + 1) / 2;
        int groupCap = Math.min(teamCap, Math.max(0, alignedAlive - scoringReserve));
        int remaining = profile.remainingTurns();
        boolean metadata = profile.teamSize() > 0 && remaining >= 0;
        boolean late = remaining < base.maximumSetupTurns() + minimumUsefulTurns + 4;
        boolean recovering = profile.recentDeactivation(base.reentryCooldown());
        boolean allow = metadata && !late && !recovering && !observation.deactivated
                && observation.energy >= minimumEnergy && !observation.tasks.isEmpty() && groupCap > 0;
        String reason = !metadata ? "unknown match size/horizon" : late ? "late match"
                : recovering ? "deactivation recovery" : observation.energy < minimumEnergy ? "low energy"
                : observation.tasks.isEmpty() ? "no current demand" : groupCap == 0 ? "reserve scorers"
                : risk ? "recent hazard" : "supported opportunity";
        TurtlePolicy adjusted = risk ? base.withRiskLimits() : base;
        return new Allocation(adjusted, teamCap, groupCap, Math.max(0, remaining), minimumUsefulTurns, true, allow, reason);
    }
}
