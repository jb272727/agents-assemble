package massim.javaagents.agents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import eis.iilang.Action;
import eis.iilang.Identifier;
import eis.iilang.Numeral;
import eis.iilang.Percept;
import massim.javaagents.MailService;
import massim.javaagents.agents.LocalMap.Direction;
import massim.javaagents.agents.LocalMap.Point;
import massim.javaagents.agents.LocalMap.Route;

/** Solo scoring with temporary builder/courier squads inside verified map teams. */
public class MukkiAgent extends Agent {
    // Assembly happens on the goal, so even a loaded worker need not move a large structure.
    private static final String PREFERRED_ROLE = "worker";
    private static final long PLANNING_BUDGET_NANOS = Long.getLong("mukki.planningBudgetMillis", 35L) * 1_000_000;
    private static final int MIN_CLEAR_ENERGY = 10;

    private enum State { SEEK_ROLE, EXPLORE, GET_BLOCK, GO_TO_GOAL, ORIENT, SUBMIT }
    private record Attempt(Observation.Task task, Point dispenser, Point pickup, int distance) {}
    private record Retirement(Attempt attempt, Point block) {}

    private final Direction heading;
    private final Random random;
    private final LocalMap map = new LocalMap();
    private final StrategyDiagnostics diagnostics = new StrategyDiagnostics(this);
    private final AssemblyCoordinator assembly = new AssemblyCoordinator(this, map);
    private final BankCollection bankCollection = new BankCollection(this);
    private final MailService mailbox;
    private TurtleAntic2 turtle;
    private Point turtleTarget;
    private int turtleStarted;
    private boolean retiring;
    private Retirement retirement;
    private boolean dynamicTurtles = true;
    private int nextPromotion, lastBankValue;
    record TurtleEvent(int step, String event, Point target, String reason) {}
    private final List<TurtleEvent> turtleEvents = new ArrayList<>();
    private State state = State.SEEK_ROLE;
    private Point position = Point.ZERO;
    private Point carriedBlock;
    private boolean droppingSolo;
    private Attempt attempt;
    private Action previousAction;
    private long lastId = -1;
    private int lastStep = -1;
    private int blockedSteps;
    private boolean active;
    private boolean startPending;
    private long planningDeadline;
    private Observation prepared;

    public MukkiAgent(String name, MailService mailbox) {
        super(name, mailbox);
        this.mailbox = mailbox;
        int index = initialHeading(name);
        heading = Direction.values()[index];
        map.setHeading(heading);
        random = new Random(name.hashCode());
        say("MukkiAgent loaded; preferred role=" + (turtles().policy().prepareConstructor() ? "constructor" : PREFERRED_ROLE)
                + " heading=" + heading.name);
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
        assembly.receive(message, sender);
        bankCollection.receive(message, sender);
        if (turtle != null) turtle.handleMessage(message, sender);
    }

    public void dynamicTurtles(boolean enabled) { dynamicTurtles = enabled; }
    boolean isTurtling() { return turtle != null; }
    Point turtleTarget() { return turtleTarget; }
    List<TurtleEvent> turtleEvents() { return List.copyOf(turtleEvents); }
    StrategyDiagnostics diagnostics() { return diagnostics; }
    Map<String, Long> strategyMetrics() { return diagnostics.snapshot(); }

    @Override
    public void prepareStep() {
        Observation observation = new Observation(getPercepts());
        if (observation.ended) {
            if (active) {
                say("simulation ended; score=" + observation.score);
                reset();
            }
            prepared = null;
            return;
        }
        if (startPending || observation.step >= 0 && lastStep >= 0 && observation.step < lastStep) {
            reset();
            startPending = false;
        }
        if (observation.actionId < 0 || observation.step < 0 || observation.actionId <= lastId) return;
        if (!active) beginMapSimulation();
        active = true;
        if (turtle != null) {
            turtle.prepareStep(); position = turtle.bankPosition();
        } else {
            reconcile(observation);
            assembly.reconcile(observation, previousAction);
        }
        lastId = observation.actionId;
        lastStep = observation.step;
        Set<Point> footprint = footprint();
        map.observeFootprint(observation, position, footprint);
        if (turtle == null) shareMap(observation, map, position, footprint);
        turtles().observe(this, observation, map, position);
        map.banks(turtles().banks(this, observation.step));
        prepared = observation;
    }

    @Override
    public Action step() {
        prepareStep();
        if (prepared == null) return null;
        Observation observation = prepared;
        prepared = null;
        planningDeadline = observation.planningDeadline(PLANNING_BUDGET_NANOS);

        Action action = chooseAction(observation);
        previousAction = action;
        diagnostics.turn(observation.step, turtle != null ? "TURTLE" : assembly.busy() ? assembly.state() : state.name(), footprint().size());
        say("step=" + observation.step + " state=" + (assembly.busy() ? assembly.state() : state) + " role=" + observation.role
                + " position=" + position + " action=" + action.toProlog()
                + " last=" + observation.lastAction + "/" + observation.lastResult
                + " score=" + observation.score + (attempt == null ? "" : " task=" + attempt.task.name()));
        return action;
    }

    private void reset() {
        endMapSimulation();
        prepared = null;
        map.clear();
        assembly.reset();
        diagnostics.reset();
        bankCollection.reset();
        turtles().remove(this);
        turtle = null; turtleTarget = null; retiring = false; retirement = null;
        nextPromotion = lastBankValue = 0; turtleEvents.clear();
        state = State.SEEK_ROLE;
        position = Point.ZERO;
        carriedBlock = null;
        droppingSolo = false;
        attempt = null;
        previousAction = null;
        lastId = -1;
        lastStep = -1;
        blockedSteps = 0;
        active = false;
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
            case "detach" -> {
                if (success) { carriedBlock = null; droppingSolo = false; }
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
        if (carriedBlock == null) droppingSolo = false;
    }

    private Action chooseAction(Observation observation) {
        map.banks(turtles().banks(this, observation.step));
        LiveTurtlePolicy.Allocation allocation = turtles().allocation(this, observation, map);
        TurtlePolicy policy = allocation.policy();
        if (turtle != null) {
            boolean canRelease = turtle.routineRelease(observation.step);
            if (retirement != null && (!turtle.bankArmor().contains(retirement.block)
                    || retirement.attempt.task.deadline() < observation.step
                    || !observation.tasks.contains(retirement.attempt.task))) retirement = null;
            Retirement stockedJob = policy.reuseBankStock() && canRelease && retirement == null
                    ? scoringFromShell(observation) : retirement;
            boolean observedActivity = policy.activityBasedRelease() ? turtle.lastActivityStep() == observation.step
                    : turtles().enemyUseSteps(this, map, turtleTarget) > 0;
            if (observedActivity || turtle.lastDonationStep() >= 0
                    && turtle.lastDonationStep() >= observation.step - policy.bankIdleTurns())
                lastBankValue = observation.step;
            boolean setupExpired = turtle.firstReadyStep() < 0 && observation.step - turtleStarted > policy.maximumSetupTurns();
            boolean dwellComplete = observation.step - (policy.activityBasedRelease() && turtle.firstReadyStep() >= 0
                    ? turtle.firstReadyStep() : turtleStarted) >= policy.minimumDwellTurns();
            boolean idle = (!policy.activityBasedRelease() || turtle.firstReadyStep() >= 0)
                    && observation.step - lastBankValue >= policy.idleTurns();
            boolean scoringOpportunity = policy.prioritizeScoring() && canRelease
                    && (stockedJob != null || scoringAfterRetirement(observation));
            boolean excess = turtles().excessBank(this, observation, allocation);
            if (!retiring && (scoringOpportunity || setupExpired || excess || dwellComplete && idle) && canRelease) {
                retiring = true;
                turtleEvents.add(new TurtleEvent(observation.step, "release", turtleTarget,
                        scoringOpportunity ? "scoring opportunity" : setupExpired ? "setup expired" : excess ? "reserve scorers" : "no recent use"));
            }
            if (retiring && canRelease) {
                if (retirement == null) retirement = stockedJob;
                Action release = turtle.retire(retirement == null ? null : retirement.block);
                if (release != null) return release;
                attempt = retirement == null ? null : retirement.attempt;
                carriedBlock = retirement == null ? null : retirement.block;
                turtleEvents.add(new TurtleEvent(observation.step, "scoring", turtleTarget,
                        retirement == null ? "handoff and shell released" : "retained bank block for " + attempt.task.name()));
                nextPromotion = observation.step + policy.reentryCooldown();
                turtle = null; turtleTarget = null; retiring = false; retirement = null; previousAction = null;
                return new Action("skip");
            }
            return turtle.step();
        }
        if (carriedBlock != null) bankCollection.collected();
        if (carriedBlock == null && attempt != null && !bankCollection.pending(map, attempt.dispenser)
                && map.collectionSources(attempt.task.blockType()).stream().noneMatch(p -> map.sameTile(p, attempt.dispenser))) {
            bankCollection.reset(); attempt = null;
        }
        if (bankCollection.failed(observation.step)) { bankCollection.reset(); if (!assembly.busy()) attempt = null; }
        if (policy.assemblyFirst()) {
            Action coordinated = assembly.choose(observation, position, planningDeadline, carriedBlock != null);
            if (coordinated != null) { if (assembly.busy()) attempt = null; return coordinated; }
        }
        if (dynamicTurtles && carriedBlock == null && !assembly.busy() && attempt == null && !observation.deactivated
                && observation.step >= nextPromotion && allocation.allowPromotion()
                && !map.marked(position, null) && mapPeers(0).stream().anyMatch(p -> !p.deactivated()
                        && map.distance(p.position(), position) <= 7 * p.movementSpeed())) {
            List<TurtleTeam.Bank> banks = turtles().banks(this, observation.step);
            if (banks.size() < allocation.groupCap()) {
                LocalMap estimates = map.decisionView(3000);
                Point target = map.dispensers().stream().filter(p -> turtles().worthwhile(this, observation, map, p, allocation))
                        .filter(p -> map.distance(position, p) <= policy.entryDistance())
                        .filter(p -> !policy.cleanSetup() || cleanSetup(p))
                        .filter(p -> !policy.prioritizeScoring() || !turtles().neededByFriendly(this, map, p))
                        .filter(p -> {
                            int setup = setupTurns(observation, estimates, p);
                            return setup <= policy.maximumSetupTurns() && allocation.enoughTime(setup)
                                    && allocation.demandLasts(observation, map.dispenserType(p), setup);
                        })
                        .max(Comparator.comparingDouble(p -> turtles().value(this, observation, map, p) - map.distance(position, p))).orElse(null);
                Attempt scoring = target == null ? null : selectTask(observation,
                        policy.prioritizeScoring() ? map.decisionView(12000) : estimates);
                if (scoring != null && (policy.prioritizeScoring() || scoring.distance <= policy.protectSoloTurns())) target = null;
                if (target != null && turtles().claim(this, map, target, map.dispenserType(target), observation.step, true)) {
                    bankCollection.reset();
                    turtle = new TurtleAntic2(getName(), mailbox, this); turtleTarget = target; turtleStarted = observation.step;
                    lastBankValue = observation.step;
                    turtleEvents.add(new TurtleEvent(observation.step, "promote", target,
                            "fresh enemy use; affordable setup; aligned support; " + allocation.reason()));
                    turtle.start(map, position, target, map.dispenserType(target));
                    return turtle.step();
                }
            }
        }
        if (carriedBlock == null && !assembly.busy() && attempt == null && !observation.deactivated && !map.marked(position, null)) {
            Action help = turtles().assist(this, observation, map, position, planningDeadline);
            if (help != null) return help;
        }
        Action coordinated = policy.assemblyFirst() ? null : assembly.choose(observation, position, planningDeadline, carriedBlock != null);
        if (coordinated != null) {
            if (assembly.busy()) attempt = null;
            return coordinated;
        }
        if (observation.deactivated) return new Action("skip");
        if (map.marked(position, carriedBlock)) {
            Route escape = map.escape(position, carriedBlock, planningDeadline);
            return escape != null && escape.firstAction() != null ? escape.firstAction() : safeFallback(observation);
        }
        if (blockedSteps >= 3) {
            blockedSteps = 0;
            return safeFallback(observation);
        }
        String scoringRole = policy.prepareConstructor() ? "constructor" : PREFERRED_ROLE;
        if (!observation.role.equals(scoringRole) && !(policy.reuseConstructor() && observation.role.equals("constructor"))) {
            state = State.SEEK_ROLE;
            if (observation.roleZones.contains(Point.ZERO)) return action("adopt", scoringRole);
            return followOrExplore(map.route(position, carriedBlock, map.roles(), null, false, planningDeadline), observation);
        }
        if (droppingSolo && carriedBlock != null) return action("detach", Direction.toward(carriedBlock).name);
        if (attempt != null && (attempt.task.deadline() < observation.step
                || observation.tasks.stream().noneMatch(t -> t.equals(attempt.task)))) {
            bankCollection.reset();
            String type = attempt.task.blockType();
            attempt = null;
            if (carriedBlock != null) {
                if (retainBlock(observation, carriedBlock, type)) return chooseSoloDelivery(observation);
                if (assembly.retainSoloBlock(observation, position, carriedBlock, type)) {
                    carriedBlock = null;
                    Action recovery = assembly.choose(observation, position, planningDeadline, false);
                    return recovery == null ? new Action("skip") : recovery;
                }
                diagnostics.event(observation.step, "discardedBlocks", "count=1 reason=no feasible replacement solo task type=" + type);
                droppingSolo = true;
                return action("detach", Direction.toward(carriedBlock).name);
            }
        }
        if (attempt == null) {
            state = State.EXPLORE;
            attempt = selectTask(observation);
            if (attempt == null) return explore(observation);
        }
        if (carriedBlock == null) {
            state = State.GET_BLOCK;
            turtles().collecting(this, attempt.dispenser);
            Action bankAction = bankCollection.acquire(observation, map, position, attempt.dispenser);
            if (bankAction != null) return bankAction;
            if (!map.sameTile(position, attempt.pickup)) {
                return followOrExplore(map.route(position, null, Set.of(attempt.pickup), null, false, planningDeadline), observation);
            }
            if (!assembly.reservePickup(attempt.dispenser)) return new Action("skip");
            Point offset = map.relative(position, attempt.dispenser);
            String direction = Direction.toward(offset).name;
            if (observation.blockAt(offset, attempt.task.blockType())) {
                if (observation.attached.contains(offset)) return new Action("skip");
                return action("attach", direction);
            }
            return action("request", direction);
        }
        return chooseSoloDelivery(observation);
    }

    private Action chooseSoloDelivery(Observation observation) {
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

    /** Transfer only an explicitly owned assembly block; never infer ownership from percepts. */
    boolean retainAssemblyBlock(Observation observation, Point block, String type) {
        return retainBlock(observation, block, type);
    }

    private boolean retainBlock(Observation observation, Point block, String type) {
        Attempt replacement = null;
        LocalMap estimates = map.decisionView(3000);
        for (Observation.Task task : observation.tasks) {
            if (!task.solo() || !task.blockType().equals(type)) continue;
            Route route = estimates.route(position, block, estimates.goals(), task.offset(), false, planningDeadline);
            if (route == null || observation.step + route.distance() + 1 > observation.taskDeadline(task)) continue;
            if (replacement == null || route.distance() < replacement.distance)
                replacement = new Attempt(task, position.add(block), position, route.distance());
        }
        if (replacement == null) return false;
        attempt = replacement; carriedBlock = block; droppingSolo = false;
        diagnostics.event(observation.step, "reusedBlocks", "count=1 task=" + attempt.task.name());
        return true;
    }

    private boolean scoringAfterRetirement(Observation observation) {
        if (map.goals().isEmpty() || observation.tasks.stream().noneMatch(Observation.Task::solo)) return false;
        LocalMap forecast = map.decisionView(12000).forPeer(position, Set.of());
        forecast.banks(map.banks().stream().filter(b -> !b.owner().equals(getName())).toList());
        forecast.excludeCollectionSource(turtleTarget);
        Attempt available = selectTask(observation, forecast);
        return available != null && observation.step + available.distance + turtle.bankArmor().size() + 1 <= observation.taskDeadline(available.task);
    }

    /** A retiring bank can spend its own stock instead of discarding it and collecting again. */
    private Retirement scoringFromShell(Observation observation) {
        if (turtle.bankArmor().isEmpty() || map.goals().isEmpty()) return null;
        String type = map.dispenserType(turtleTarget);
        Retirement best = null;
        LocalMap forecast = map.decisionView(12000);
        for (Observation.Task task : observation.tasks) {
            if (!task.solo() || !task.blockType().equals(type) || task.deadline() < observation.step) continue;
            for (Direction side : Direction.values()) {
                Point block = side.offset;
                if (!turtle.bankArmor().contains(block)) continue;
                Route delivery = forecast.forPeer(position, Set.of(block)).route(position, block, forecast.goals(),
                        task.offset(), false, planningDeadline);
                if (delivery == null) continue;
                int turns = turtle.bankArmor().size() - 1 + delivery.distance() + 2; // Detach others, transition, submit.
                if (observation.step + turns > observation.taskDeadline(task)) continue;
                if (best == null || turns < best.attempt.distance)
                    best = new Retirement(new Attempt(task, turtleTarget, position, turns), block);
            }
        }
        return best;
    }

    private boolean cleanSetup(Point target) {
        Set<Point> ring = Set.of(Direction.N.offset, Direction.E.offset, Direction.S.offset, Direction.W.offset);
        if (!map.fitsFootprint(target, ring, false)) return false;
        for (Direction side : Direction.values()) if (map.fitsFootprint(target.add(side.offset), ring, false)) return true;
        return false;
    }

    private int setupTurns(Observation o, LocalMap estimates, Point target) {
        Set<Point> pickups = new java.util.HashSet<>();
        for (Direction side : Direction.values()) {
            Point p = target.subtract(side.offset);
            if (estimates.fits(p, null, false)) pickups.add(p);
        }
        if (o.role.equals("constructor")) {
            Route route = estimates.route(position, null, pickups, null, false, planningDeadline);
            return route == null ? Integer.MAX_VALUE : route.distance() + 9;
        }
        int best = Integer.MAX_VALUE;
        for (Point zone : estimates.roles()) {
            if (System.nanoTime() >= planningDeadline) break;
            Route adopt = estimates.route(position, null, Set.of(zone), null, false, planningDeadline);
            Route approach = adopt == null ? null : estimates.route(zone, null, pickups, null, false, planningDeadline);
            if (approach != null) best = Math.min(best, adopt.distance() + 1 + approach.distance() + 9);
        }
        return best;
    }

    private Attempt selectTask(Observation observation) {
        return selectTask(observation, map);
    }

    private Attempt selectTask(Observation observation, LocalMap estimates) {
        List<Attempt> candidates = new ArrayList<>();
        Set<Point> goals = estimates.goals();
        if (goals.isEmpty()) return null;
        for (Observation.Task task : observation.tasks) {
            if (!task.solo() || task.deadline() < observation.step) continue;
            for (Point dispenser : estimates.collectionSources(task.blockType())) {
                for (Direction direction : Direction.values()) {
                    Point pickup = dispenser.subtract(direction.offset);
                    if (!estimates.fits(pickup, null, false)) continue;
                    int estimate = estimates.distance(position, pickup) + goals.stream()
                            .mapToInt(p -> estimates.distance(pickup, p)).min().orElse(0);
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
            Route pickup = estimates.route(position, null, Set.of(candidate.pickup), null, false, planningDeadline);
            if (pickup == null) continue;
            Route delivery = estimates.collectionView(candidate.dispenser).route(candidate.pickup, estimates.relative(candidate.pickup, candidate.dispenser), goals,
                    candidate.task.offset(), false, planningDeadline);
            if (delivery == null) continue;
            int distance = pickup.distance() + delivery.distance() + 2 + Math.max(0, estimates.collectionWait(candidate.dispenser) - pickup.distance());
            if (observation.step + distance > observation.taskDeadline(candidate.task)) continue;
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

    private Set<Point> footprint() {
        if (turtle != null) return turtle.bankArmor();
        if (assembly.busy()) return assembly.footprint();
        return carriedBlock == null ? Set.of() : Set.of(carriedBlock);
    }
}
