package massim.javaagents.agents;

import java.util.*;

/** Bounded counters for productive work and the reasons planning did not produce it. */
final class StrategyDiagnostics {
    private final Agent owner;
    private final Map<String, Long> counts = new TreeMap<>();
    StrategyDiagnostics(Agent owner) { this.owner = owner; }
    void reset() { counts.clear(); }
    void count(String name) { add(name, 1); }
    void add(String name, long amount) { counts.merge(name, amount, Long::sum); }
    Map<String, Long> snapshot() { return Map.copyOf(counts); }
    void event(int step, String name, String details) {
        count(name);
        owner.say("strategy-event step=" + step + " event=" + name + " " + details);
    }
    void turn(int step, String state, int blocks) {
        count("turns." + state);
        if (blocks > 0) { count("carryingTurns"); add("carriedBlockTurns", blocks); }
        if (step % 50 == 0) owner.say("strategy-counters step=" + step + " " + counts);
    }
}
