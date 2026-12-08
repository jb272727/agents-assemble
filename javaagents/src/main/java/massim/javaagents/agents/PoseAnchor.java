package massim.javaagents.agents;

import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Recover external translation from unique consecutive static landmark observations. */
final class PoseAnchor {
    private Map<String, List<Point>> landmarks = Map.of();
    private int step = -2;
    void reset() { landmarks = Map.of(); step = -2; }
    Point correct(Observation o, Point predicted, MapTopology topology) {
        Map<String, List<Point>> current = new HashMap<>();
        for (Observation.Thing t : o.things) if (t.type().equals("dispenser"))
            current.computeIfAbsent(t.type() + ":" + t.details(), ignored -> new ArrayList<>()).add(t.position());
        Set<Point> corrections = new HashSet<>();
        if (o.step == step + 1) {
            for (var entry : current.entrySet()) {
                List<Point> previous = landmarks.getOrDefault(entry.getKey(), List.of());
                if (previous.size() != 1 || entry.getValue().size() != 1) continue;
                // The old landmark must remain visible under every possible external
                // move. Otherwise a newly encountered dispenser of the same type
                // could be mistaken for the old one at the edge of vision.
                if (topology.distance(predicted, previous.get(0)) > o.vision() - o.maximumEnemySpeed()) continue;
                Point inferred = previous.get(0).subtract(entry.getValue().get(0));
                Point correction = topology.relative(predicted, inferred);
                if (correction.distance(Point.ZERO) <= o.maximumEnemySpeed()) corrections.add(correction);
            }
        }
        Point actual = corrections.size() == 1 ? predicted.add(corrections.iterator().next()) : predicted;
        Map<String, List<Point>> absolute = new HashMap<>();
        current.forEach((k, v) -> absolute.put(k, v.stream().map(actual::add).toList()));
        landmarks = absolute; step = o.step;
        return actual;
    }
}
