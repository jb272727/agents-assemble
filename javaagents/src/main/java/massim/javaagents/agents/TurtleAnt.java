package massim.javaagents.agents;

import eis.iilang.*;
import massim.javaagents.MailService;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import static massim.javaagents.agents.LocalMap.*;

/** Armor at the first known dispenser; serve queued shell donations before replenishing. */
public class TurtleAnt extends Agent {
    private static final long PLANNING_BUDGET_NANOS = Long.getLong("mukki.planningBudgetMillis", 35L) * 1_000_000;
    private static final Set<Point> SIDES = Set.of(Direction.N.offset, Direction.E.offset,
            Direction.S.offset, Direction.W.offset);
    private enum State { SEEK_ROLE, EXPLORE, PREPARE, COLLECT, OCCUPY, GUARD, RELEASE, WAIT_FOR_COLLECTION, REBUILD }
    private record Message(Percept percept, String sender, String simulation) {}
    private record RequestId(String sender, String token) {}
    private record BlockRequest(RequestId id, Point offset) {}
    private record BlockReply(BlockRequest request, String status) {}
    private static final class Handoff {
        final BlockRequest request;
        final Point tile;
        final Set<Point> shell;
        boolean released;
        boolean collected;
        boolean cancelled;
        TurtleRebuildPlan rebuild;
        Handoff(BlockRequest request, Point tile, Set<Point> shell) {
            this.request = request;
            this.tile = tile;
            this.shell = Set.copyOf(shell);
        }
    }

    private final int armorSize;
    private final Direction heading;
    private LocalMap map = new LocalMap();
    private final Agent owner;
    private boolean dynamic;
    private final PoseAnchor anchor = new PoseAnchor();
    private final Queue<Message> inbox = new ConcurrentLinkedQueue<>();
    private final Deque<BlockRequest> requests = new ArrayDeque<>();
    private final Map<RequestId, BlockReply> replies = new HashMap<>();
    private Set<Point> armor = Set.of();
    private Point position = Point.ZERO;
    private Point dispenser;
    private String blockType;
    private Point pickup;
    private Handoff handoff;
    // Restore the most recent donation first, then the shell it was donated from.
    private final Deque<Handoff> deferredHandoffs = new ArrayDeque<>();
    private State state = State.SEEK_ROLE;
    private Action previousAction;
    private long lastId = -1;
    private int lastStep = -1;
    private boolean active;
    private boolean startPending;
    private long deadline;
    private Observation prepared;
    private int engagedUntil = -1;
    private boolean defensiveRotation;
    private int lastEnergy = -1;
    private boolean engaged;
    private boolean unsafe;
    private boolean attacked;
    private int observedDamage;
    private boolean retarget;
    private int firstReadyStep = -1, lastDonationStep = -1;
    private int lastActivityStep = -1;

    public TurtleAnt(String name, MailService mailbox) { this(name, mailbox, 4); }

    protected TurtleAnt(String name, MailService mailbox, int armorSize) {
        this(name, mailbox, armorSize, null);
    }

    protected TurtleAnt(String name, MailService mailbox, int armorSize, Agent owner) {
        super(name, mailbox);
        this.owner = owner == null ? this : owner;
        dynamic = owner != null;
        this.armorSize = armorSize;
        heading = Direction.values()[Math.floorMod(name.hashCode(), 4)];
        map.setHeading(heading);
        say(getClass().getSimpleName() + " loaded; armor=" + armorSize + " preferred role=constructor");
    }

    @Override public void handlePercept(Percept percept) {}

    @Override public void handleMessage(Percept message, String sender) {
        if (owner.isTeammate(sender)) inbox.add(new Message(message, sender, owner.mapSimulation()));
    }

    void start(LocalMap shared, Point pose, Point target, String type) {
        map = shared; position = pose; selectDispenser(target, type);
    }
    void dedicatedAllocation() { dynamic = false; }
    Point bankPosition() { return position; }
    Set<Point> bankArmor() { return armor; }
    int firstReadyStep() { return firstReadyStep; }
    int lastDonationStep() { return lastDonationStep; }
    int lastActivityStep() { return lastActivityStep; }
    boolean routineRelease(int step) {
        return !unsafe && !attacked && !engaged && step > engagedUntil && handoff == null
                && deferredHandoffs.isEmpty() && requests.isEmpty()
                && inbox.stream().noneMatch(m -> m.percept.getName().equals("turtleRelease")
                && owner.isTeammate(m.sender) && owner.mapSimulation().equals(m.simulation));
    }
    Action retire() { return retire(null); }
    Action retire(Point keep) {
        prepared = null;
        Point side = Arrays.stream(Direction.values()).map(d -> d.offset)
                .filter(p -> armor.contains(p) && !p.equals(keep)).findFirst().orElse(null);
        if (side != null) {
            previousAction = action("detach", Direction.toward(side).name);
            return previousAction;
        }
        owner.turtles().remove(owner);
        return null;
    }

    @Override public void setPercepts(List<Percept> added, List<Percept> removed) {
        super.setPercepts(added, removed);
        if (!active && added.stream().anyMatch(p -> p.getName().equals("simStart"))) startPending = true;
    }

    @Override public void prepareStep() {
        Observation observation = new Observation(owner.getPercepts());
        if (observation.ended) {
            reset();
            return;
        }
        if (startPending || observation.step >= 0 && lastStep >= 0 && observation.step < lastStep) {
            // Initial/post-simEnd state is already reset; retain mail delivered before our first step.
            if (lastStep >= 0) reset();
            startPending = false;
        }
        if (observation.actionId < 0 || observation.step < 0 || observation.actionId <= lastId) return;
        if (!active) owner.beginMapSimulation();
        active = true;
        reconcile(observation);
        position = anchor.correct(observation, position, map.topology());
        lastId = observation.actionId;
        lastStep = observation.step;
        map.observeFootprint(observation, position, armor);
        unsafe = observation.deactivated || map.markedFootprint(position, armor);
        attacked = lastEnergy >= 0 && observation.energy < lastEnergy && !observation.lastAction.equals("clear");
        if (attacked) observedDamage = Math.max(observedDamage, lastEnergy - observation.energy);
        lastEnergy = observation.energy;
        if (owner.turtles().policy().activityBasedRelease()) engaged = firstReadyStep >= 0
                && dispenser != null && map.distance(position, dispenser) <= 1
                && TurtleAnticGuard.threatened(observation, map, armor);
        if (engaged || attacked) lastActivityStep = observation.step;
        owner.shareMap(observation, map, position, armor);
        owner.turtles().observe(owner, observation, map, position);
        publishBank(observation);
        prepared = observation;
    }

    @Override public Action step() {
        prepareStep();
        if (prepared == null) return null;
        Observation observation = prepared;
        prepared = null;
        deadline = observation.planningDeadline(PLANNING_BUDGET_NANOS);
        receiveMessages();
        requests.removeIf(request -> {
            if (owner.isTeammate(request.id.sender)) return false;
            replies.put(request.id, new BlockReply(request, "cancelled"));
            return true;
        });
        if (handoff != null && (!owner.isTeammate(handoff.request.id.sender)
                || deferredHandoffs.stream().anyMatch(h -> !owner.isTeammate(h.request.id.sender)))) {
            cancelHandoffs();
            pickup = null;
        }
        if (dispenser != null && routineRelease(observation.step) && owner.turtles().banks(owner, observation.step).stream()
                .anyMatch(b -> b.owner().compareTo(owner.getName()) < 0 && map.sameTile(b.target(), dispenser))) retarget = true;
        if (retarget && !observation.deactivated && !map.markedFootprint(position, armor)) {
            if (!armor.isEmpty()) { previousAction = action("detach", Direction.toward(armor.iterator().next()).name); prepared = null; return previousAction; }
            owner.turtles().remove(owner); dispenser = pickup = null; blockType = null; retarget = false;
        }
        if (dispenser == null) {
            map.dispensers().stream().sorted(Comparator.comparingDouble((Point p) ->
                            map.distance(position, p) - owner.turtles().value(owner, observation, map, p))
                    .thenComparingInt(Point::x).thenComparingInt(Point::y))
                    .filter(p -> owner.turtles().claim(owner, map, p, map.dispenserType(p), observation.step, dynamic)).findFirst()
                    .ifPresent(p -> selectDispenser(p, map.dispenserType(p)));
        }
        Action action = choose(observation);
        if ((attacked || owner.turtles().hasDistress(owner)) && !observation.deactivated) action = respondToThreat(observation, action);
        defensiveRotation = (state == State.GUARD || state == State.OCCUPY && needsSafeReturn())
                && action.getName().equals("rotate") && enemyNear(observation);
        publishBank(observation);
        previousAction = action;
        say("step=" + observation.step + " behavior=" + getClass().getSimpleName() + " state=" + state
                + " position=" + position + " armor=" + armor.size() + " action=" + action.toProlog()
                + " last=" + observation.lastAction + "/" + observation.lastResult);
        return action;
    }

    private void reset() {
        owner.endMapSimulation();
        owner.turtles().remove(owner);
        anchor.reset();
        resetGuard();
        prepared = null;
        map.clear();
        armor = Set.of();
        position = Point.ZERO;
        dispenser = null;
        blockType = null;
        pickup = null;
        handoff = null;
        deferredHandoffs.clear();
        requests.clear();
        replies.clear();
        inbox.clear();
        previousAction = null;
        lastId = -1;
        lastStep = -1;
        active = false;
        state = State.SEEK_ROLE;
        engagedUntil = -1; engaged = false; defensiveRotation = false; lastEnergy = -1;
        unsafe = attacked = false; observedDamage = 0;
        retarget = false;
        firstReadyStep = lastDonationStep = -1;
        lastActivityStep = -1;
    }

    private void reconcile(Observation observation) {
        if (defensiveRotation && observation.lastAction.equals("rotate") && observation.lastResult.equals("success")) {
            engagedUntil = observation.step + 9; // Success was on the preceding simulation turn.
            lastActivityStep = observation.step;
        }
        engaged = armor.size() >= armorSize && dispenser != null && map.distance(position, dispenser) <= 1
                && observation.things.stream().anyMatch(t -> t.type().equals("entity") && !t.details().equals(observation.team)
                && map.distance(position.add(t.position()), dispenser) <= 2);
        if (previousAction != null && previousAction.getName().equals(observation.lastAction)
                && previousAction.getParameters().stream().map(Observation::value).toList().equals(observation.lastParams)
                && observation.lastResult.equals("success")) {
            List<String> params = observation.lastParams;
            switch (observation.lastAction) {
                case "move" -> position = position.add(direction(params.get(0)).offset);
                case "rotate" -> armor = LocalMap.rotate(armor, params.get(0).equals("cw"));
                case "attach" -> {
                    Point offset = direction(params.get(0)).offset;
                    if (observation.attached.contains(offset) && observation.blockAt(offset)) {
                        Set<Point> updated = new HashSet<>(armor);
                        updated.add(offset);
                        armor = Set.copyOf(updated);
                    }
                }
                case "detach" -> {
                    Point offset = direction(params.get(0)).offset;
                    Set<Point> updated = new HashSet<>(armor);
                    updated.remove(offset);
                    armor = Set.copyOf(updated);
                    if (handoff != null && !handoff.released && handoff.request.offset.equals(offset)) {
                        handoff.released = true;
                        lastDonationStep = observation.step;
                        reply(handoff.request, "released");
                    }
                }
                default -> { }
            }
        }
        if (observation.deactivated) {
            armor = Set.of();
            cancelHandoffs();
            while (!requests.isEmpty()) reply(requests.remove(), "cancelled");
        } else {
            armor = armor.stream().filter(p -> observation.attached.contains(p) && observation.blockAt(p))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }

    private void receiveMessages() {
        Message message;
        while ((message = inbox.poll()) != null) {
            if (!owner.isTeammate(message.sender) || !owner.mapSimulation().equals(message.simulation)) continue;
            List<Parameter> params = message.percept.getParameters();
            switch (message.percept.getName()) {
                case "turtleCancel" -> {
                    if (params.size() != 1) break;
                    RequestId id = new RequestId(message.sender, Observation.value(params.get(0)));
                    requests.removeIf(r -> {
                        if (!r.id.equals(id)) return false;
                        reply(r, "cancelled");
                        return true;
                    });
                    if (handoff != null && handoff.request.id.equals(id)) handoff.cancelled = true;
                    deferredHandoffs.stream().filter(h -> h.request.id.equals(id)).forEach(h -> h.cancelled = true);
                }
                case "dispenserHint" -> {
                    if (dispenser == null && params.size() == 6
                            && params.get(2) instanceof Numeral step && params.get(3) instanceof Numeral x
                            && params.get(4) instanceof Numeral y
                            && step.getValue().doubleValue() == step.getValue().intValue()
                            && x.getValue().doubleValue() == x.getValue().intValue()
                            && y.getValue().doubleValue() == y.getValue().intValue()) {
                        MapSyncManager.Location location = new MapSyncManager.Location(Observation.value(params.get(0)),
                                Observation.value(params.get(1)), new Point(x.getValue().intValue(), y.getValue().intValue()),
                                step.getValue().intValue());
                        owner.localLocation(location, Integer.MAX_VALUE).filter(p -> owner.turtles().claim(owner, map, p,
                                Observation.value(params.get(5)), lastStep, dynamic))
                                .ifPresent(p -> selectDispenser(p, Observation.value(params.get(5))));
                    }
                }
                case "turtleRelease" -> {
                    if (params.size() != 3 || !(params.get(1) instanceof Numeral x)
                            || !(params.get(2) instanceof Numeral y)) break;
                    BlockRequest request = new BlockRequest(new RequestId(message.sender, Observation.value(params.get(0))),
                            new Point(x.getValue().intValue(), y.getValue().intValue()));
                    BlockReply previous = replies.get(request.id);
                    if (previous != null) {
                        sendReply(request, previous.request.equals(request) ? previous.status : "invalid_token");
                    } else if (x.getValue().doubleValue() != request.offset.x()
                            || y.getValue().doubleValue() != request.offset.y() || !SIDES.contains(request.offset)) {
                        reply(request, "invalid_tile");
                    } else if (dispenser == null || !map.sameTile(position, dispenser)
                            || handoff == null && armor.size() != armorSize) {
                        reply(request, "not_ready");
                    } else if (!armor.contains(request.offset)) {
                        reply(request, "unavailable");
                    } else {
                        requests.add(request);
                        reply(request, "queued");
                    }
                }
                default -> { }
            }
        }
    }

    private void selectDispenser(Point point, String type) {
        dispenser = point;
        blockType = type;
        map.rememberDispenser(point, type);
    }

    private Action choose(Observation observation) {
        if (observation.deactivated) return new Action("skip");
        if (map.markedFootprint(position, armor)) {
            return follow(map.escapeFootprint(position, armor, deadline), observation);
        }
        // Constructor has the same building actions and can carry armor even on a fixed server.
        if (!observation.role.equals("constructor") && !observation.role.equals("digger")) {
            state = State.SEEK_ROLE;
            if (observation.roleZones.contains(Point.ZERO)) return action("adopt", "constructor");
            return follow(map.routeFootprint(position, armor, map.roles(), null, false, deadline), observation);
        }
        if (dispenser == null) {
            state = State.EXPLORE;
            return explore(observation);
        }
        if (handoff != null) {
            Action action = handleHandoff(observation);
            if (action != null) return action;
        }
        if (armor.size() >= armorSize) {
            if (!map.sameTile(position, dispenser)) {
                state = State.OCCUPY;
                Action guard = needsSafeReturn() ? guard(observation, map, position, dispenser, armor) : null;
                if (guard != null) return guard;
                return follow(map.routeFootprint(position, armor, Set.of(dispenser), null, false, deadline), observation);
            }
            while (!requests.isEmpty()) {
                BlockRequest request = requests.remove();
                if (!armor.contains(request.offset)) { reply(request, "unavailable"); continue; }
                handoff = new Handoff(request, position.add(request.offset), armor);
                return handleHandoff(observation);
            }
            state = State.GUARD;
            Action defense = guard(observation, map, position, dispenser, armor);
            return respondToThreat(observation, defense);
        }
        if (pickup == null) pickup = selectPickup();
        if (pickup == null) {
            Route approach = map.approachFootprint(position, armor, dispenser, deadline);
            return approach != null ? follow(approach, observation) : explore(observation);
        }
        if (armor.isEmpty()) {
            Action preparation = prepare(observation);
            if (preparation != null) { state = State.PREPARE; return preparation; }
        }
        state = State.COLLECT;
        if (!map.sameTile(position, pickup)) {
            return follow(map.routeFootprint(position, armor, Set.of(pickup), null, false, deadline), observation);
        }
        Point front = map.relative(position, dispenser);
        if (armor.contains(front)) return rotateForPickup(front, observation);
        if (observation.blockAt(front, blockType)) {
            return observation.attached.contains(front) ? new Action("skip") : action("attach", Direction.toward(front).name);
        }
        return action("request", Direction.toward(front).name);
    }

    /** A null result away from D delegates travel back to the shared controller. */
    protected Action guard(Observation observation, LocalMap map, Point position, Point dispenser, Set<Point> armor) {
        if (!map.sameTile(position, dispenser)) return null;
        return armorSize == 3 ? TurtleAnticGuard.react(observation, map, position, armor) : new Action("skip");
    }
    protected boolean needsSafeReturn() { return true; }
    protected void resetGuard() {}

    private Point selectPickup() {
        Point best = null;
        int bestCost = Integer.MAX_VALUE;
        for (Direction direction : Direction.values()) {
            Point candidate = dispenser.subtract(direction.offset);
            Route route = map.routeFootprint(position, armor, Set.of(candidate), null, false, deadline);
            if (route == null) continue;
            int cost = route.distance();
            for (Point offset : SIDES) {
                if (map.obstacle(candidate.add(offset))) cost += 4;
                if (map.obstacle(dispenser.add(offset))) cost += 4;
            }
            if (cost < bestCost) { best = candidate; bestCost = cost; }
        }
        return best;
    }

    /** Make room for the rotating armor and its final footprint before collecting blocks. */
    private Action prepare(Observation observation) {
        Set<Point> needed = new HashSet<>();
        for (Point offset : SIDES) {
            needed.add(pickup.add(offset));
            needed.add(dispenser.add(offset));
        }
        List<Point> obstructions = new ArrayList<>();
        for (Point point : needed) if (map.obstacle(point)) obstructions.add(point);
        for (Observation.Thing thing : observation.things) {
            Point point = position.add(thing.position());
            if (thing.type().equals("block") && needed.stream().anyMatch(p -> map.sameTile(p, point))
                    && !map.sameTile(point, dispenser)
                    && !observation.attached.contains(thing.position())) obstructions.add(point);
        }
        obstructions.sort(Comparator.comparingInt(position::distance).thenComparingInt(Point::x).thenComparingInt(Point::y));
        for (Point point : obstructions) {
            Point offset = map.relative(position, point);
            if (offset.distance(Point.ZERO) == 1 && observation.can("clear") && observation.energy > 10) {
                return clear(offset);
            }
            Set<Point> adjacent = new HashSet<>();
            for (Direction direction : Direction.values()) adjacent.add(point.add(direction.offset));
            Route route = map.routeFootprint(position, armor, adjacent, null, false, deadline);
            if (route != null && route.firstAction() != null) return route.firstAction();
        }
        return null;
    }

    private Action rotateForPickup(Point front, Observation observation) {
        for (int turns = 1; turns <= 3; turns++) {
            for (boolean clockwise : new boolean[]{true, false}) {
                Set<Point> rotated = armor;
                for (int i = 0; i < turns; i++) rotated = LocalMap.rotate(rotated, clockwise);
                if (!rotated.contains(front) && map.fitsFootprint(position, LocalMap.rotate(armor, clockwise), false)) {
                    return action("rotate", clockwise ? "cw" : "ccw");
                }
            }
        }
        return clearAdjacent(observation);
    }

    private Action handleHandoff(Observation observation) {
        if (handoff.cancelled && armor.equals(handoff.shell)) {
            return finishHandoff(observation, "cancelled");
        }
        if (handoff.cancelled && !handoff.released) {
            return finishHandoff(observation, "cancelled");
        }
        if (!handoff.released) {
            state = State.RELEASE;
            if (armor.contains(handoff.request.offset)) {
                return action("detach", Direction.toward(handoff.request.offset).name);
            }
            return finishHandoff(observation, "unavailable");
        }
        if (armor.size() < handoff.shell.size() - 1) {
            cancelHandoffs();
            return null;
        }
        if (!handoff.collected) {
            state = State.WAIT_FOR_COLLECTION;
            Point offset = map.relative(position, handoff.tile);
            if (offset.distance(Point.ZERO) > observation.vision()) {
                return follow(map.routeFootprint(position, armor, Set.of(dispenser), null, false, deadline), observation);
            }
            // Attached to the requester but still on the handed-off tile is NOT collected yet.
            if (observation.blockAt(offset)) {
                if (handoff.cancelled && !observation.attached.contains(offset) && offset.distance(Point.ZERO) == 1) {
                    if (armor.contains(offset)) return finishHandoff(observation, "cancelled");
                    return action("attach", Direction.toward(offset).name);
                }
                return new Action("skip");
            }
            handoff.collected = true;
        }
        if (map.sameTile(position, dispenser) && armor.equals(handoff.shell)) {
            return finishHandoff(observation, "rebuilt");
        }
        if (handoff.rebuild == null) {
            // Keep serving physical stock at D before committing to the refill trip.
            if (map.sameTile(position, dispenser)) {
                for (Iterator<BlockRequest> next = requests.iterator(); next.hasNext();) {
                    BlockRequest request = next.next();
                    if (!armor.contains(request.offset)) continue; // This side needs replenishment first.
                    next.remove();
                    deferredHandoffs.addLast(handoff);
                    handoff = new Handoff(request, position.add(request.offset), armor);
                    return handleHandoff(observation);
                }
            }
            handoff.rebuild = TurtleRebuildPlan.select(map, position, armor, dispenser,
                    handoff.shell, handoff.request.offset, deadline);
            if (handoff.rebuild == null) return clearAdjacent(observation);
        }
        state = State.REBUILD;
        Action action = handoff.rebuild.next(observation, map, position, armor, dispenser, blockType, deadline);
        return action != null ? action : clearAdjacent(observation);
    }

    private Action finishHandoff(Observation observation, String status) {
        reply(handoff.request, status);
        handoff = deferredHandoffs.pollLast();
        return handoff == null ? null : handleHandoff(observation);
    }

    private void cancelHandoffs() {
        if (handoff != null) reply(handoff.request, "cancelled");
        handoff = null;
        while (!deferredHandoffs.isEmpty()) reply(deferredHandoffs.removeLast().request, "cancelled");
    }

    private Action follow(Route route, Observation observation) {
        return route != null && route.firstAction() != null ? route.firstAction() : clearAdjacent(observation);
    }

    private Action explore(Observation observation) {
        return follow(map.exploreFootprint(position, armor, heading, deadline), observation);
    }

    private Action clearAdjacent(Observation observation) {
        if (observation.can("clear") && observation.energy > 10) {
            for (Direction direction : Direction.values()) {
                if (map.obstacle(position.add(direction.offset)) && !armor.contains(direction.offset)) return clear(direction.offset);
            }
        }
        return new Action("skip");
    }

    private void reply(BlockRequest request, String status) {
        replies.put(request.id, new BlockReply(request, status));
        sendReply(request, status);
    }

    private void sendReply(BlockRequest request, String status) {
        owner.sendMessage(TurtleMessages.status(request.id.token, status, request.offset.x(), request.offset.y(),
                blockType == null ? "unknown" : blockType), request.id.sender, getName());
    }

    private boolean enemyNear(Observation o) {
        return o.things.stream().anyMatch(t -> t.type().equals("entity") && !t.details().equals(o.team)
                && t.position().distance(Point.ZERO) <= 5);
    }

    private Action respondToThreat(Observation o, Action defense) {
        if ((attacked || engaged && (defense.getName().equals("skip") || owner.turtles().hasDistress(owner))) && dispenser != null) {
            // A clear failure is not attack evidence. Only confirmed visible enemies are targets.
            Point enemy = o.things.stream().filter(t -> t.type().equals("entity") && !t.details().equals(o.team))
                    .map(Observation.Thing::position).min(Comparator.comparingInt(p -> p.distance(Point.ZERO))).orElse(null);
            owner.turtles().distress(owner, o, map, position, dispenser, enemy, attacked);
            if (enemy != null && o.canDamage(enemy)) return clear(enemy);
            if (attacked && enemy != null && o.energy <= 2 * observedDamage && handoff == null
                    && owner.mapPeers(0).stream().noneMatch(p -> !p.deactivated() && p.role().equals("digger")
                            && map.distance(p.position(), position) <= 7 * p.movementSpeed())) {
                Point attacker = position.add(enemy);
                for (Direction d : Direction.values()) if (map.fitsFootprint(position.add(d.offset), armor, false)
                        && map.distance(position.add(d.offset), attacker) > enemy.distance(Point.ZERO)) return d.move();
            }
        } else owner.turtles().cancelDistress(owner);
        return defense;
    }

    private void publishBank(Observation o) {
        if (dispenser == null) { owner.turtles().remove(owner); return; }
        if (firstReadyStep < 0 && !o.deactivated && armor.size() == armorSize && map.sameTile(position, dispenser)) firstReadyStep = o.step;
        boolean ready = !o.deactivated && map.sameTile(position, dispenser) && !armor.isEmpty()
                && (handoff == null ? armor.size() == armorSize : handoff.rebuild == null && !handoff.cancelled);
        int serviceWait = handoff == null ? 0 : 3;
        owner.turtles().publish(owner, new TurtleTeam.Bank(owner.getName(), dispenser, position, blockType, armor,
                handoff != null && handoff.released ? handoff.tile : null,
                handoff == null ? "" : handoff.request.id.sender,
                ready, ready ? serviceWait : 8, dynamic, o.step));
    }

    private static Direction direction(String name) {
        return Arrays.stream(Direction.values()).filter(d -> d.name.equals(name)).findFirst().orElseThrow();
    }

    private static Action action(String name, String parameter) { return new Action(name, new Identifier(parameter)); }
    private static Action clear(Point offset) { return new Action("clear", new Numeral(offset.x()), new Numeral(offset.y())); }
}
