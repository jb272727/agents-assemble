package massim.javaagents.agents;

import org.json.JSONObject;

/** Observable admission/release thresholds; a cap is permission, never a staffing quota. */
public record TurtlePolicy(String name, int maximumActive, int enemyObservations, int trafficAge,
                           int entryDistance, int maximumSetupTurns, int minimumDwellTurns,
                           int idleTurns, int bankIdleTurns, int reentryCooldown, int protectSoloTurns,
                           int minimumAlternativeDistance, boolean assemblyFirst, boolean reuseConstructor,
                           boolean prepareConstructor, int minimumDispenserUpperBound,
                           boolean prioritizeScoring, boolean cleanSetup, boolean activityBasedRelease,
                           boolean reuseBankStock) {
    public static TurtlePolicy fromJSON(JSONObject json) {
        return new TurtlePolicy(json.optString("name", "opportunistic"),
                json.optInt("max-active", -1), json.optInt("enemy-observations", 2),
                json.optInt("traffic-age", 6), json.optInt("entry-distance", 5),
                json.optInt("max-setup-turns", 18), json.optInt("min-dwell-turns", 6),
                json.optInt("idle-turns", 8), json.optInt("bank-idle-turns", 12),
                json.optInt("reentry-cooldown", 24), json.optInt("protect-solo-turns", 16),
                json.optInt("min-alternative-distance", 0), json.optBoolean("assembly-first", true),
                json.optBoolean("reuse-constructor", true), json.optBoolean("prepare-constructor", false),
                json.optInt("min-dispenser-upper-bound", 1), json.optBoolean("prioritize-scoring", false),
                json.optBoolean("clean-setup", false), json.optBoolean("activity-based-release", false),
                json.optBoolean("reuse-bank-stock", false));
    }
    public TurtlePolicy {
        if (maximumActive < -1 || maximumActive > 4 || enemyObservations < 1 || trafficAge < 1
                || entryDistance < 0 || maximumSetupTurns < 0 || minimumDwellTurns < 0
                || idleTurns < 1 || bankIdleTurns < 0 || reentryCooldown < 0 || protectSoloTurns < 0
                || minimumAlternativeDistance < 0 || minimumDispenserUpperBound < 1) throw new IllegalArgumentException("Invalid turtle thresholds");
    }

    TurtlePolicy withRiskLimits() {
        return new TurtlePolicy(name, maximumActive, enemyObservations + 1, trafficAge,
                Math.min(entryDistance, 2), Math.min(maximumSetupTurns, 10), minimumDwellTurns,
                Math.min(idleTurns, 2), bankIdleTurns, Math.max(reentryCooldown, 60), protectSoloTurns,
                minimumAlternativeDistance, assemblyFirst, reuseConstructor, prepareConstructor,
                minimumDispenserUpperBound, prioritizeScoring, cleanSetup, activityBasedRelease, reuseBankStock);
    }
}
