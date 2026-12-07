package massim.javaagents.agents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.HashMap;
import java.util.Map;

import eis.iilang.Action;
import eis.iilang.Identifier;
import eis.iilang.Function;
import eis.iilang.Numeral;
import eis.iilang.Percept;
import massim.javaagents.MailService;
import massim.javaagents.agents.LocalMap.Direction;
import massim.javaagents.agents.LocalMap.Point;
import massim.javaagents.agents.LocalMap.Route;

/** Each worker independently collects and delivers blocks for one-block tasks. */
public class MukkiAgent extends Agent {
    // All agents adopt worker and attempt independent one-block deliveries.
    private static final String PREFERRED_ROLE = "worker";
    private static final long PLANNING_BUDGET_NANOS = 35_000_000;
    private static final int MIN_CLEAR_ENERGY = 10;

    private final Map<String, Point> agentOffsets = new HashMap<>();
    private final Map<String, Point> teammatePositions = new HashMap<>();

    private enum State { SEEK_ROLE, EXPLORE, GET_BLOCK, GO_TO_GOAL, ORIENT, SUBMIT }
    private record Attempt(Observation.Task task, Point dispenser, Point pickup, int distance) {}

    private final Direction heading;
    private final Random random;
    private final LocalMap map = new LocalMap();
    private State state = State.SEEK_ROLE;
    private Point position = Point.ZERO;
    private Point carriedBlock;
    private Attempt attempt;
    private Action previousAction;
    private long lastId = -1;
    private int lastStep = -1;
    private int blockedSteps;
    private boolean active;
    private boolean startPending;
    private long planningDeadline;

    public MukkiAgent(String name, MailService mailbox) {
        super(name, mailbox);
        agentOffsets.put(getName(), Point.ZERO);
        int index = initialHeading(name);
        heading = Direction.values()[index];
        map.setHeading(heading);
        random = new Random(name.hashCode());
        say("MukkiAgent loaded; preferred role=" + PREFERRED_ROLE + " heading=" + heading.name);
    }

    private static int initialHeading(String name) {
        int start = name.length();
        while (start > 0 && Character.isDigit(name.charAt(start - 1))) start--;
        if (start < name.length()) {
            try { return Math.floorMod(Integer.parseInt(name.substring(start)) - 1, 4); }
            catch (NumberFormatException ignored) { }
        }
        return Math.floorMod(name.hashCode(), 4);
    }

    @Override
    public void setPercepts(List<Percept> addList, List<Percept> delList) {
        super.setPercepts(addList, delList);
        if (!active && addList.stream().anyMatch(p -> p.getName().equals("simStart"))) startPending = true;
    }

    @Override
    public void handlePercept(Percept percept) {
        // The configured client polls complete snapshots through setPercepts().
    }

    @Override
    public void handleMessage(Percept message, String sender) {
        if (message.getName().equals("position")) {
            List<eis.iilang.Parameter> params = message.getParameters();

            if (params.size() != 2
                    || !(params.get(0) instanceof Numeral)
                    || !(params.get(1) instanceof Numeral)) {
                return;
            }

            int x = ((Numeral) params.get(0)).getValue().intValue();
            int y = ((Numeral) params.get(1)).getValue().intValue();

            teammatePositions.put(sender, new Point(x, y));
        }
    }

    @Override
    public Action step() {
        Observation observation = new Observation(getPercepts());
        if (observation.ended) {
            if (active) {
                say("simulation ended; score=" + observation.score);
                reset();
            }
            return null;
        }
        if (startPending || observation.step >= 0 && lastStep >= 0 && observation.step < lastStep) {
            reset();
            startPending = false;
        }
        if (observation.actionId < 0 || observation.step < 0 || observation.actionId <= lastId) return null;
        active = true;
        reconcile(observation);
        lastId = observation.actionId;
        lastStep = observation.step;

        broadcastPosition();

        map.observe(observation, position, carriedBlock);
        planningDeadline = System.nanoTime() + PLANNING_BUDGET_NANOS;

        Action action = chooseAction(observation);
        previousAction = action;
        say("step=" + observation.step + " state=" + state + " role=" + observation.role
                + " position=" + position + " action=" + action.toProlog()
                + " last=" + observation.lastAction + "/" + observation.lastResult
                + " score=" + observation.score + (attempt == null ? "" : " task=" + attempt.task.name()));
        return action;
    }

    private void broadcastPosition() {
        Percept message = new Percept(
                "position",
                new Numeral(position.x()),
                new Numeral(position.y())
        );

        broadcast(message, getName());
    }

    private void reset() {
        map.clear();
        state = State.SEEK_ROLE;
        position = Point.ZERO;
        carriedBlock = null;
        attempt = null;
        previousAction = null;
        lastId = -1;
        lastStep = -1;
        blockedSteps = 0;
        active = false;
        teammatePositions.clear();
        agentOffsets.clear();
        agentOffsets.put(getName(), Point.ZERO);
    }

    /** Only a confirmed result for our previous action may change the local pose. */
    private void reconcile(Observation observation) {
        if (previousAction == null || !previousAction.getName().equals(observation.lastAction)) return;
        List<String> params = previousAction.getParameters().stream().map(Observation::value).toList();
        if (!params.equals(observation.lastParams)) return;
        boolean success = observation.lastResult.equals("success");
        switch (observation.lastAction) {
            case "move" -> {
                if (success) {
                    Direction direction = Arrays.stream(Direction.values())
                            .filter(d -> d.name.equals(params.get(0))).findFirst().orElseThrow();
                    position = position.add(direction.offset);
                    blockedSteps = 0;
                } else if (!observation.lastResult.equals("failed_random")) blockedSteps++;
            }
            case "attach" -> {
                Point offset = Arrays.stream(Direction.values()).filter(d -> d.name.equals(params.get(0)))
                        .findFirst().orElseThrow().offset;
                if (success && attempt != null && observation.attached.contains(offset)
                        && observation.blockAt(offset, attempt.task.blockType())) carriedBlock = offset;
            }
            case "rotate" -> {
                if (success && carriedBlock != null) carriedBlock = carriedBlock.rotate(params.get(0).equals("cw"));
            }
            case "submit" -> {
                if (success) {
                    attempt = null;
                    carriedBlock = null;
                    state = State.EXPLORE;
                }
            }
            default -> { }
        }
        // Do not infer ownership from other agents' visible attached(x,y) percepts.
        if (carriedBlock != null && (!observation.attached.contains(carriedBlock)
                || attempt != null && !observation.blockAt(carriedBlock, attempt.task.blockType()))) {
            carriedBlock = null;
        }
    }

    private Action chooseAction(Observation observation) {
        if (observation.deactivated) return new Action("skip");
        if (map.marked(position, carriedBlock)) {
            Route escape = map.escape(position, carriedBlock, planningDeadline);
            return escape != null && escape.firstAction() != null ? escape.firstAction() : safeFallback(observation);
        }
        if (blockedSteps >= 3) {
            blockedSteps = 0;
            return safeFallback(observation);
        }
        if (!observation.role.equals(PREFERRED_ROLE)) {
            state = State.SEEK_ROLE;
            if (observation.roleZones.contains(Point.ZERO)) return action("adopt", PREFERRED_ROLE);
            return followOrExplore(map.route(position, carriedBlock, map.roles(), null, false, planningDeadline), observation);
        }
        if (attempt == null) {
            state = State.EXPLORE;
            attempt = selectTask(observation);
            if (attempt == null) return explore(observation);
        }
        if (carriedBlock == null) {
            state = State.GET_BLOCK;
            if (!position.equals(attempt.pickup)) {
                return followOrExplore(map.route(position, null, Set.of(attempt.pickup), null, false, planningDeadline), observation);
            }
            Point offset = attempt.dispenser.subtract(position);
            String direction = Direction.toward(offset).name;
            if (observation.blockAt(offset, attempt.task.blockType())) {
                if (observation.attached.contains(offset)) return new Action("skip");
                return action("attach", direction);
            }
            return action("request", direction);
        }
        Set<Point> goals = map.goals();
        if (goals.contains(position) && observation.goalZones.contains(Point.ZERO)) {
            state = State.ORIENT;
            if (carriedBlock.equals(attempt.task.offset())) {
                state = State.SUBMIT;
                return action("submit", attempt.task.name());
            }
        } else state = State.GO_TO_GOAL;
        // Search rotations together with movement; the final pose must match the task.
        return followOrExplore(map.route(position, carriedBlock, goals, attempt.task.offset(), false, planningDeadline), observation);
    }

    private Attempt selectTask(Observation observation) {
        List<Attempt> candidates = new ArrayList<>();
        Set<Point> goals = map.goals();
        if (goals.isEmpty()) return null;
        for (Observation.Task task : observation.tasks) {
            if (task.deadline() < observation.step) continue;
            for (Point dispenser : map.dispensers(task.blockType())) {
                for (Direction direction : Direction.values()) {
                    Point pickup = dispenser.subtract(direction.offset);
                    if (!map.fits(pickup, null, false)) continue;
                    int estimate = position.distance(pickup) + goals.stream()
                            .mapToInt(pickup::distance).min().orElse(0);
                    candidates.add(new Attempt(task, dispenser, pickup, estimate));
                }
            }
        }
        candidates.sort(Comparator.comparingInt(Attempt::distance).thenComparing(a -> a.task.name())
                .thenComparingInt(a -> a.pickup.x()).thenComparingInt(a -> a.pickup.y()));
        Attempt best = null;
        for (Attempt candidate : candidates) {
            if (System.nanoTime() >= planningDeadline) break;
            if (best != null && candidate.distance >= best.distance) break;
            Route pickup = map.route(position, null, Set.of(candidate.pickup), null, false, planningDeadline);
            if (pickup == null) continue;
            Route delivery = map.route(candidate.pickup, candidate.dispenser.subtract(candidate.pickup), goals,
                    candidate.task.offset(), false, planningDeadline);
            if (delivery == null) continue;
            int distance = pickup.distance() + delivery.distance() + 3;
            if (observation.step + distance > candidate.task.deadline()) continue;
            if (best == null || distance < best.distance) {
                best = new Attempt(candidate.task, candidate.dispenser, candidate.pickup, distance);
            }
        }
        return best;
    }

    private Action followOrExplore(Route route, Observation observation) {
        return route != null && route.firstAction() != null ? route.firstAction() : explore(observation);
    }

    private Action explore(Observation observation) {
        Route route = map.explore(position, carriedBlock, heading, planningDeadline);
        return route != null && route.firstAction() != null ? route.firstAction() : safeFallback(observation);
    }

    private Action safeFallback(Observation observation) {
        List<Direction> directions = new ArrayList<>(List.of(Direction.values()));
        Collections.shuffle(directions, random);
        for (Direction direction : directions) {
            if (map.fits(position.add(direction.offset), carriedBlock, false)) return direction.move();
        }
        if (observation.can("clear") && observation.energy > MIN_CLEAR_ENERGY) {
            for (Direction direction : directions) {
                Point target = position.add(direction.offset);
                if (map.obstacle(target) && !map.marked(target, null)) {
                    return new Action("clear", new Numeral(direction.offset.x()), new Numeral(direction.offset.y()));
                }
            }
        }
        return new Action("skip");
    }

    private static Action action(String name, String parameter) {
        return new Action(name, new Identifier(parameter));
    }
}
