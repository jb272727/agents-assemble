package massim.javaagents.agents;

import eis.iilang.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Versioned whole-task agreements inside a verified map team. Ownership still requires real actions. */
final class AssemblyCoordinator {
    private static final int LEASE = 8, STALL = 18, ADMISSION_NODES = 8000;
    private static final Set<String> ACTIONS = Set.of("request", "attach", "detach", "rotate", "connect", "submit");
    private record Message(String sender, String simulation, int step, String token, String op, List<Parameter> data) {}
    private record Available(int step, boolean free, String stock, Point block) {}
    private record Claim(String sender, int step, Point goal, int radius, int finish, boolean committed) {}
    private record Source(int started, int step, Point dispenser) {}
    private record Report(int step, int progress, int index, Point block) {}

    private static final class Build {
        final String id;
        final AssemblyPlan plan;
        final int proposed;
        List<AssemblyPlan.Assignment> assignments;
        AssemblyPlan.Delivery base;
        final Set<String> accepted = new HashSet<>();
        final Map<String, Report> reports = new HashMap<>();
        final Map<String, String> entities = new HashMap<>();
        final Map<String, Integer> excluded = new HashMap<>();
        int revision, index, offered, ready = -1, turn = -1, progress, finish, lastRepair = -100, repairSince = -1;
        boolean committed, armed, connected, completed, needsRepair;
        Build(String id, AssemblyPlan plan, AssemblyPlan.Schedule schedule, int step) {
            this.id = id; this.plan = plan; base = plan.base; assignments = schedule.assignments();
            proposed = offered = progress = step; finish = step + schedule.turns() + 4;
        }
        AssemblyPlan.Part part() { return plan.parts.get(index); }
        AssemblyPlan.Assignment current() { return assignments.stream().filter(a -> a.index() == index).findFirst().orElse(null); }
        Set<String> crew() {
            Set<String> result = new LinkedHashSet<>();
            assignments.stream().filter(a -> a.index() >= index).forEach(a -> result.add(a.courier()));
            return result;
        }
    }

    private static final class Job {
        final String token, builder, entity;
        final int revision, finish;
        final Observation.Task task;
        final Point goal;
        final List<AssemblyPlan.Part> parts;
        final List<AssemblyPlan.Assignment> assignments;
        String manifest;
        int index, active, heartbeat, progress, turn = -1, lastRepair = -100;
        boolean committed, connected, detached;
        Job(String token, String builder, String entity, int revision, int finish, Observation.Task task, Point goal,
            List<AssemblyPlan.Part> parts, List<AssemblyPlan.Assignment> assignments, int index, int active, int step) {
            this.token = token; this.builder = builder; this.entity = entity; this.revision = revision; this.finish = finish;
            this.task = task; this.goal = goal; this.parts = List.copyOf(parts); this.assignments = List.copyOf(assignments);
            this.index = index; this.active = active; heartbeat = progress = step;
        }
        AssemblyPlan.Assignment assignment() { return assignments.stream().filter(a -> a.index() == index).findFirst().orElseThrow(); }
        AssemblyPlan.Part part() { return parts.get(index); }
    }

    private final MukkiAgent owner;
    private final LocalMap map;
    private final BankCollection bank;
    private final Deque<Message> inbox = new ArrayDeque<>();
    private final Map<String, Available> available = new HashMap<>();
    private final Map<String, Claim> claims = new HashMap<>();
    private final Map<String, Source> sources = new HashMap<>();
    private final Map<Point, Integer> badSites = new HashMap<>();
    private final Map<String, Integer> retired = new HashMap<>();
    private final Map<Point, String> blocks = new LinkedHashMap<>();
    private Build build;
    private Job job;
    private Point directBlock, cleanupRoot, yieldTarget, lastTarget;
    private Source pickup;
    private Observation observation;
    private Point position;
    private long deadline;
    private int sequence, retryAfter, candidateCursor, salvageSince = -1, routeFailures, sourceWait;
    private boolean lost;

    AssemblyCoordinator(MukkiAgent owner, LocalMap map) { this.owner = owner; this.map = map; bank = new BankCollection(owner); }
    Set<Point> footprint() { return Set.copyOf(blocks.keySet()); }
    boolean busy() { return build != null || job != null || !blocks.isEmpty(); }
    boolean committed() { return build != null && build.committed || job != null && job.committed; }
    String state() { return build != null ? (build.committed ? "BUILD/" : "AGREE/") + build.index : job != null ? "COURIER" : "RECOVER"; }
    private StrategyDiagnostics diagnostics() { return owner.diagnostics(); }

    boolean retainSoloBlock(Observation current, Point currentPosition, Point block, String type) {
        if (busy() || !capable(current) || current.tasks.stream().noneMatch(t -> t.requirements().size() > 1
                && current.taskDeadline(t) > current.step + 8 && t.requirements().stream().anyMatch(r -> r.blockType().equals(type)))) return false;
        observation = current; position = currentPosition; blocks.put(block, type); directBlock = block; salvageSince = current.step;
        diagnostics().event(current.step, "retainedSoloStock", "type=" + type + " for=assembly");
        return true;
    }

    void reset() {
        bank.reset(); inbox.clear(); available.clear(); claims.clear(); sources.clear(); badSites.clear(); retired.clear(); blocks.clear();
        build = null; job = null; directBlock = cleanupRoot = yieldTarget = lastTarget = null; pickup = null; observation = null;
        retryAfter = sequence = candidateCursor = routeFailures = sourceWait = 0; salvageSince = -1; lost = false;
    }

    void receive(Percept percept, String sender) {
        bank.receive(percept, sender);
        if (!percept.getName().equals("assembly") || !owner.isTeammate(sender)) return;
        try {
            List<Parameter> p = percept.getParameters();
            if (p.size() != 5 || !(p.get(4) instanceof ParameterList data) || inbox.size() >= 512) return;
            List<Parameter> parameters = new ArrayList<>(); data.forEach(parameters::add);
            inbox.addLast(new Message(sender, Observation.value(p.get(0)), integer(p.get(1)),
                    Observation.value(p.get(2)), Observation.value(p.get(3)), List.copyOf(parameters)));
        } catch (IllegalArgumentException | ClassCastException ignored) { }
    }

    void reconcile(Observation current, Action previous) {
        if (previous != null && previous.getName().equals(current.lastAction)
                && previous.getParameters().stream().map(Observation::value).toList().equals(current.lastParams)
                && current.lastResult.equals("success")) {
            switch (current.lastAction) {
                case "move" -> progress(current.step);
                case "rotate" -> {
                    Map<Point, String> rotated = new LinkedHashMap<>();
                    blocks.forEach((p, type) -> rotated.put(p.rotate(current.lastParams.get(0).equals("cw")), type));
                    blocks.clear(); blocks.putAll(rotated);
                    if (directBlock != null) directBlock = directBlock.rotate(current.lastParams.get(0).equals("cw"));
                    progress(current.step);
                }
                case "attach" -> {
                    Observation.Requirement requirement = build != null ? build.plan.root : job != null ? job.part().requirement() : null;
                    Point offset = Arrays.stream(Direction.values()).filter(d -> d.name.equals(current.lastParams.get(0)))
                            .map(d -> d.offset).findFirst().orElse(null);
                    if (requirement != null && offset != null && current.attached.contains(offset) && current.blockAt(offset, requirement.blockType())) {
                        blocks.put(offset, requirement.blockType()); directBlock = offset; progress(current.step);
                    }
                }
                case "connect" -> {
                    if (build != null && build.current() != null && entity(build.current().courier()).equals(current.lastParams.get(0))) {
                        Observation.Requirement requirement = build.part().requirement();
                        if (current.attached.contains(requirement.offset()) && visibleBlock(current, requirement.offset(), requirement.blockType())) {
                            blocks.put(requirement.offset(), requirement.blockType()); build.connected = true;
                        } else lost = true;
                    }
                    if (job != null && current.lastParams.get(0).equals(job.entity)) job.connected = true;
                    progress(current.step);
                }
                case "detach" -> {
                    blocks.clear(); directBlock = cleanupRoot = null;
                    if (job != null) job.detached = true;
                    progress(current.step);
                }
                case "submit" -> {
                    if (build != null && current.lastParams.get(0).equals(build.plan.task.name())) {
                        build.completed = true; blocks.clear(); directBlock = null;
                    }
                }
                default -> { }
            }
        } else if (current.lastAction.equals("connect")) {
            if (build != null) { build.turn = -1; build.armed = false; }
            if (job != null) job.turn = -1;
        }
        if (blocks.entrySet().removeIf(e -> !current.attached.contains(e.getKey()) || !visibleBlock(current, e.getKey(), e.getValue()))) lost = true;
        if (directBlock != null && !blocks.containsKey(directBlock)) { blocks.clear(); directBlock = cleanupRoot = null; }
    }

    private static boolean visibleBlock(Observation current, Point offset, String type) {
        return offset.distance(Point.ZERO) > current.vision() || current.blockAt(offset, type);
    }
    private void progress(int step) {
        if (build != null) build.progress = step;
        if (job != null) job.progress = step;
    }

    Action choose(Observation current, Point currentPosition, long planningDeadline, boolean soloCarrying) {
        observation = current; position = currentPosition; deadline = planningDeadline;
        if (!blocks.isEmpty()) bank.collected();
        processInbox(soloCarrying);
        available.entrySet().removeIf(e -> !owner.isTeammate(e.getKey()) || current.step - e.getValue().step() > LEASE);
        claims.entrySet().removeIf(e -> !owner.isTeammate(e.getValue().sender()) || current.step - e.getValue().step() > LEASE);
        sources.entrySet().removeIf(e -> !owner.isTeammate(e.getKey()) || current.step - e.getValue().step() > 3);
        retired.entrySet().removeIf(e -> e.getValue() < current.step);
        badSites.entrySet().removeIf(e -> e.getValue() <= current.step);
        if (pickup != null && (soloCarrying || !blocks.isEmpty() || current.step - pickup.step() > 1)) { broadcast("", "unsource"); pickup = null; }
        if (lost) abort("lost block");
        lost = false;
        advertise(!busy() && !soloCarrying && capable(current) || build == null && job == null && blocks.size() == 1 && capable(current));
        if (current.deactivated) return busy() ? new Action("skip") : null;
        if (blocks.isEmpty()) { cleanupRoot = null; salvageSince = -1; }
        if (cleanupRoot != null) return detach(cleanupRoot);
        if (busy() && map.markedFootprint(position, footprint())) return escape();
        if (build != null) return builderAction();
        if (job != null) return courierAction();
        if (!blocks.isEmpty()) return recover();
        if (yieldTarget != null) {
            Point target = yieldTarget; yieldTarget = null;
            Route route = map.route(position, null, Set.of(target), null, false, deadline);
            if (route != null && route.firstAction() != null) return route.firstAction();
        }
        if (!soloCarrying && capable(current) && current.step >= retryAfter && !map.marked(position, null)) {
            startBuild();
            if (build != null) return builderAction();
        }
        return null;
    }

    private static boolean capable(Observation current) {
        Observation.RoleInfo role = current.roles.get(current.role);
        return !current.deactivated && current.energy > 0 && role != null && role.actions().containsAll(ACTIONS) && role.speed(1) > 0;
    }
    private boolean free(MapSyncManager.Peer peer) {
        Available state = available.get(peer.name());
        return map.banks().stream().noneMatch(b -> b.owner().equals(peer.name()))
                && state != null && state.free() && observation.step - state.step() <= 2 && !peer.deactivated()
                && (peer.blocks() == 0 || peer.blocks() == 1 && !state.stock().isEmpty())
                && peer.energy() > 0 && peer.movementSpeed() > 0 && peer.actions().containsAll(ACTIONS);
    }
    private List<MapSyncManager.Peer> candidates() { return owner.mapPeers(1).stream().filter(this::free).toList(); }

    private void startBuild() {
        List<MapSyncManager.Peer> peers = candidates();
        if (peers.isEmpty()) { diagnostics().count("admission.noCrew"); return; }
        List<Point> goals = map.goals().stream().filter(p -> !badSite(p))
                .filter(p -> observation.roles.get(observation.role).speed(blocks.size()) > 0 || map.sameTile(p, position))
                .sorted(Comparator.comparingInt((Point p) -> map.distance(position, p) + Math.min(12, map.goalAge(p) / 10))
                        .thenComparingInt(Point::x).thenComparingInt(Point::y)).limit(32).toList();
        if (goals.isEmpty()) { diagnostics().count("admission.noGoal"); return; }
        List<Observation.Task> tasks = observation.tasks.stream().filter(t -> t.requirements().size() > 1
                        && observation.taskDeadline(t) >= observation.step + 12)
                .sorted(Comparator.comparingInt((Observation.Task t) -> t.requirements().size())
                        .thenComparing(Comparator.comparingInt(Observation.Task::reward).reversed()).thenComparing(Observation.Task::name)).toList();
        LocalMap estimates = map.decisionView(ADMISSION_NODES);
        int combinations = tasks.size() * goals.size();
        for (int attempt = 0; attempt < Math.min(4, combinations) && estimates.canSearch(deadline); attempt++) {
            int choice = Math.floorMod(candidateCursor++, combinations);
            Observation.Task task = tasks.get(choice / goals.size()); Point goal = goals.get(choice % goals.size());
            if (claims.values().stream().anyMatch(c -> map.distance(c.goal(), goal) <= radius(task) + c.radius())) {
                diagnostics().count("admission.claimedSite"); continue;
            }
            AssemblyPlan plan = AssemblyPlan.at(task, goal, position, estimates, blocks, deadline);
            if (plan == null) { diagnostics().count("admission.shapeOrBase." + estimates.searchFailure()); continue; }
            Map<String, Point> stock = carried(peers);
            List<MapSyncManager.Peer> usable = peers.stream().filter(p -> p.blocks() == 0 || compatibleStock(p, plan)).toList();
            AssemblyPlan.Schedule schedule = AssemblyPlan.schedule(plan, 0, plan.base.turns(), usable, Map.of(), stock, stockTypes(usable), estimates, deadline);
            if (schedule == null) { diagnostics().count("admission.incompleteSchedule." + estimates.searchFailure()); continue; }
            if (observation.step + schedule.turns() + 4 > observation.taskDeadline(task)) { diagnostics().count("admission.deadline"); continue; }
            build = new Build(owner.getName() + "/" + (++sequence), plan, schedule, observation.step);
            peers.forEach(p -> build.entities.put(p.name(), p.entity()));
            salvageSince = -1;
            claim();
            diagnostics().event(observation.step, "proposals", "assembly=" + build.id + " task=" + task.name()
                    + " goal=" + goal + " assignments=" + schedule.assignments() + " expectedFinish=" + build.finish);
            return;
        }
        retryAfter = observation.step + 2;
    }

    private boolean compatibleStock(MapSyncManager.Peer peer, AssemblyPlan plan) {
        Available state = available.get(peer.name());
        return state != null && plan.parts.stream().anyMatch(p -> p.requirement().blockType().equals(state.stock()));
    }
    private Map<String, Point> carried(List<MapSyncManager.Peer> peers) {
        Map<String, Point> result = new HashMap<>();
        for (MapSyncManager.Peer peer : peers) {
            if (peer.blocks() != 1) continue;
            Report report = build == null ? null : build.reports.get(peer.name());
            if (report != null && observation.step - report.step() <= 2 && report.block() != null) result.put(peer.name(), report.block());
            else {
                Available state = available.get(peer.name());
                if (state != null && observation.step - state.step() <= 2 && state.block().distance(Point.ZERO) == 1) result.put(peer.name(), state.block());
            }
        }
        return result;
    }
    private Map<String, String> stockTypes(List<MapSyncManager.Peer> peers) {
        Map<String, String> result = new HashMap<>();
        for (MapSyncManager.Peer peer : peers) {
            if (peer.blocks() != 1) continue;
            Available state = available.get(peer.name());
            if (state != null && !state.stock().isEmpty() && observation.step - state.step() <= 2) result.put(peer.name(), state.stock());
            else if (build != null) {
                Report report = build.reports.get(peer.name());
                if (report != null && report.block() != null && report.index() < build.plan.parts.size())
                    result.put(peer.name(), build.plan.parts.get(report.index()).requirement().blockType());
            }
        }
        return result;
    }

    private Action builderAction() {
        if (build.completed) { finishBuild("complete"); return null; }
        if (!capable(observation) || !taskActive(build.plan.task)) { abort("task expired or role unavailable"); return recover(); }
        if (map.goalRemoved(build.plan.goal)) { abort("goal moved"); return recover(); }
        if (map.obstacle(build.plan.goal) || build.plan.task.shape().stream().anyMatch(p -> map.obstacle(build.plan.goal.add(p)))) {
            abort("assembly site blocked"); return recover();
        }
        claim();
        reserveSources();
        if (build.index == build.plan.parts.size()) {
            if (!matchesTask(build.plan.task)) { abort("incomplete structure"); return recover(); }
            if (!observation.goalZones.contains(Point.ZERO)) return route(build.plan.goal, build.plan.task.shape());
            return new Action("submit", new Identifier(build.plan.task.name()));
        }
        for (String helper : build.crew()) {
            MapSyncManager.Peer peer = peer(helper, 2);
            Report report = build.reports.get(helper);
            if (peer == null || peer.deactivated() || !peer.actions().containsAll(ACTIONS)
                    || build.accepted.contains(helper) && report != null && observation.step - report.step() > LEASE) {
                if (build.connected && build.current().courier().equals(helper)) { abort("connected helper unavailable"); return recover(); }
                build.excluded.put(helper, observation.step + LEASE); build.needsRepair = true;
            }
            send(helper, build.id, build.committed ? "commit" : "pulse", new Numeral(build.revision), new Numeral(build.index));
        }
        if (build.connected) return new Action("skip");
        if (observation.step - build.progress > STALL && observation.step - build.lastRepair >= LEASE) build.needsRepair = true;
        if (build.needsRepair) {
            if (!repair()) return build == null ? recover() : new Action("skip");
        }
        if (!build.committed) {
            if (observation.step <= build.proposed) return new Action("skip"); // Same-step feasible proposals arbitrate before recruitment.
            if (build.accepted.containsAll(build.crew()) && observation.step > build.offered) {
                build.committed = true; build.progress = observation.step;
                reserveSources();
                for (String helper : build.crew()) send(helper, build.id, "commit", new Numeral(build.revision), new Numeral(build.index));
                diagnostics().event(observation.step, "commits", "assembly=" + build.id + " revision=" + build.revision + " crew=" + build.crew());
            } else {
                if (observation.step - build.offered > LEASE) {
                    for (String helper : build.crew()) if (!build.accepted.contains(helper)) build.excluded.put(helper, observation.step + LEASE);
                    build.needsRepair = true;
                }
                if ((observation.step - build.offered) % 2 == 0 || observation.step == build.proposed + 1) offerCrew();
                return new Action("skip");
            }
        }
        if (blocks.isEmpty()) return acquire(build.base, build.plan.root.blockType());
        Set<Point> assembled = assembled();
        if (!map.sameTile(position, build.plan.goal) || !blocks.keySet().equals(assembled)) return route(build.plan.goal, assembled);
        if (!observation.goalZones.contains(Point.ZERO)) { abort("goal moved"); return recover(); }
        if (!helperReady()) { build.turn = -1; build.armed = false; return new Action("skip"); }
        if (build.turn < observation.step) {
            build.turn = observation.step + 2; build.armed = false;
            send(build.current().courier(), build.id, "arm", new Numeral(build.revision), new Numeral(build.index), new Numeral(build.turn));
        }
        if (build.turn == observation.step && build.armed) return connect(entity(build.current().courier()), build.part().parent());
        return new Action("skip");
    }

    private Set<Point> assembled() {
        Set<Point> result = new HashSet<>(build.plan.task.shape());
        for (int i = build.index; i < build.plan.parts.size(); i++) result.remove(build.plan.parts.get(i).requirement().offset());
        return result;
    }
    private void reserveSources() {
        if (!build.committed && build.revision == 0 && blocks.isEmpty()) return;
        List<Point> sources = new ArrayList<>();
        if (blocks.isEmpty()) sources.add(build.base.dispenser());
        build.assignments.stream().filter(a -> a.index() >= build.index).forEach(a -> sources.add(a.delivery().dispenser()));
        owner.turtles().reserveTaskSources(owner, sources);
    }
    private boolean helperReady() {
        MapSyncManager.Peer peer = peer(build.current().courier(), 0);
        return build.ready >= observation.step - 2 && peer != null && peer.blocks() == 1
                && map.sameTile(peer.position(), build.current().delivery().destination())
                && visibleBlock(observation, build.part().requirement().offset(), build.part().requirement().blockType());
    }

    private boolean repair() {
        if (build.repairSince < 0) build.repairSince = observation.step;
        if (observation.step - build.repairSince > STALL) { abort("repair exhausted"); return false; }
        if (observation.step - build.lastRepair < 3) return false;
        build.lastRepair = observation.step;
        List<MapSyncManager.Peer> peers = owner.mapPeers(1).stream().filter(p -> capablePeer(p)
                && build.excluded.getOrDefault(p.name(), -1) < observation.step
                && (free(p) || build.crew().contains(p.name()))).toList();
        Map<Integer, AssemblyPlan.Assignment> fixed = new HashMap<>();
        for (AssemblyPlan.Assignment assignment : build.assignments) {
            Report report = build.reports.get(assignment.courier());
            if (assignment.index() >= build.index && report != null && report.index() == assignment.index() && report.block() != null
                    && observation.step - report.step() <= 2 && peers.stream().anyMatch(p -> p.name().equals(assignment.courier()))) fixed.put(assignment.index(), assignment);
        }
        LocalMap estimates = map.decisionView(ADMISSION_NODES);
        int ready = build.base.turns();
        if (!blocks.isEmpty()) {
            Route root = estimates.routeFootprint(position, footprint(), Set.of(build.plan.goal), assembled(), false, deadline);
            if (root == null) { diagnostics().count("repair.builderRoute." + estimates.searchFailure()); return false; }
            ready = root.distance();
        }
        AssemblyPlan.Schedule schedule = AssemblyPlan.schedule(build.plan, build.index, ready, peers, fixed, carried(peers), stockTypes(peers), estimates, deadline);
        if (schedule == null || observation.step + schedule.turns() + 4 > observation.taskDeadline(build.plan.task)) {
            diagnostics().count("repair.noFeasibleCrew"); return false;
        }
        Set<String> oldCrew = build.crew(); int oldRevision = build.revision;
        List<AssemblyPlan.Assignment> assignments = new ArrayList<>(build.assignments.stream().filter(a -> a.index() < build.index).toList());
        assignments.addAll(schedule.assignments()); build.assignments = List.copyOf(assignments);
        build.revision++; build.accepted.clear(); build.committed = build.needsRepair = build.armed = false;
        build.repairSince = -1;
        peers.forEach(p -> build.entities.put(p.name(), p.entity()));
        build.turn = build.ready = -1; build.offered = build.progress = observation.step;
        build.finish = observation.step + schedule.turns() + 4;
        for (String helper : oldCrew) if (!build.crew().contains(helper)) send(helper, build.id, "cancel", new Numeral(oldRevision));
        offerCrew();
        diagnostics().event(observation.step, "repairs", "assembly=" + build.id + " revision=" + build.revision + " retainedBlocks=" + blocks.size());
        return true;
    }
    private boolean capablePeer(MapSyncManager.Peer p) {
        return !p.deactivated() && p.energy() > 0 && p.movementSpeed() > 0 && p.actions().containsAll(ACTIONS);
    }

    private Action courierAction() {
        if (!capable(observation) || !taskActive(job.task) || observation.step - job.heartbeat > LEASE || peer(job.builder, 2) == null) {
            abort("builder unavailable or task expired"); return recover();
        }
        sendPulse();
        if (!job.committed) return new Action("skip");
        if (job.detached) { send(job.builder, job.token, "released", new Numeral(job.revision), new Numeral(job.index)); return new Action("skip"); }
        if (job.connected) return detach(directBlock);
        if (blocks.isEmpty()) return acquire(job.assignment().delivery(), job.part().requirement().blockType());
        if (job.index != job.active) return route(job.assignment().staging(), Set.of(job.assignment().delivery().blockOffset()));
        if (!atDelivery()) return route(job.assignment().delivery().destination(), Set.of(job.assignment().delivery().blockOffset()));
        send(job.builder, job.token, "ready", new Numeral(job.revision), new Numeral(job.index));
        if (job.turn == observation.step) return connect(job.entity, directBlock);
        if (job.turn < observation.step) job.turn = -1;
        return new Action("skip");
    }
    private void sendPulse() {
        Point block = directBlock == null ? Point.ZERO : directBlock;
        send(job.builder, job.token, "pulse", new Numeral(job.revision), new Numeral(job.index), new Numeral(job.progress), xy(block));
    }
    private boolean atDelivery() {
        return map.sameTile(position, job.assignment().delivery().destination())
                && blocks.keySet().equals(Set.of(job.assignment().delivery().blockOffset()));
    }

    private Action escape() {
        if (job != null) {
            job.turn = -1; job.progress = observation.step; sendPulse();
            if (job.detached) send(job.builder, job.token, "released", new Numeral(job.revision), new Numeral(job.index));
            else if (job.connected) return detach(directBlock);
        }
        if (build != null) {
            reserveSources();
            build.turn = -1; build.armed = false; build.progress = observation.step;
            for (String helper : build.crew()) send(helper, build.id, "pause", new Numeral(build.revision), new Numeral(build.index));
            if (build.connected) return new Action("skip");
        }
        Observation.RoleInfo role = observation.roles.get(observation.role);
        Route escape = role != null && role.speed(blocks.size()) > 0 ? map.escapeFootprint(position, footprint(), deadline) : null;
        if (escape != null && escape.firstAction() != null) {
            diagnostics().count("hazard.escapedWithStock"); return escape.firstAction();
        }
        if (!blocks.isEmpty()) { abort("hazard with no loaded escape"); discard("no loaded escape"); return releaseAction(); }
        return new Action("skip");
    }

    private Action acquire(AssemblyPlan.Delivery delivery, String type) {
        if (bank.failed(observation.step) || !bank.pending(map, delivery.dispenser())
                && map.collectionSources(type).stream().noneMatch(p -> map.sameTile(p, delivery.dispenser()))) {
            // Another participant can briefly cover our dispenser while leaving with its block.
            // Let that participant finish moving instead of pausing the entire agreement.
            if (!bank.failed(observation.step) && type.equals(map.dispenserType(delivery.dispenser())) && ++sourceWait <= LEASE) {
                return map.sameTile(position, delivery.pickup()) ? new Action("skip") : route(delivery.pickup(), null);
            }
            bank.reset();
            if (build != null) {
                AssemblyPlan.Delivery alternative = AssemblyPlan.delivery(map.decisionView(3000), position, type,
                        delivery.destination(), delivery.blockOffset(), deadline);
                if (alternative != null) {
                    build.base = alternative; build.needsRepair = true;
                    diagnostics().count("repair.baseSourceChanged");
                }
            } else requestRepair("source unavailable");
            return new Action("skip");
        }
        sourceWait = 0;
        owner.turtles().collecting(owner, delivery.dispenser());
        Action donation = bank.acquire(observation, map, position, delivery.dispenser());
        if (donation != null) return donation;
        if (!map.sameTile(position, delivery.pickup())) return route(delivery.pickup(), null);
        if (!reservePickup(delivery.dispenser())) return new Action("skip");
        Point offset = map.relative(position, delivery.dispenser());
        if (offset.distance(Point.ZERO) != 1) { requestRepair("pickup changed"); return new Action("skip"); }
        if (observation.blockAt(offset, type)) return observation.attached.contains(offset) ? new Action("skip")
                : new Action("attach", new Identifier(Direction.toward(offset).name));
        return new Action("request", new Identifier(Direction.toward(offset).name));
    }

    boolean reservePickup(Point dispenser) {
        if (owner.mapTeamMembers().size() < 2) return true;
        if (pickup == null || !map.sameTile(pickup.dispenser(), dispenser)) pickup = new Source(observation.step, observation.step, dispenser);
        pickup = new Source(pickup.started(), observation.step, dispenser);
        broadcast("", "source", xy(dispenser), new Numeral(pickup.started()));
        if (pickup.started() == observation.step) return false;
        for (var entry : sources.entrySet()) {
            Source other = entry.getValue();
            if (map.sameTile(other.dispenser(), dispenser) && (other.started() < pickup.started()
                    || other.started() == pickup.started() && entry.getKey().compareTo(owner.getName()) < 0)) return false;
        }
        return true;
    }

    private Action route(Point target, Set<Point> required) {
        if (lastTarget == null || !map.sameTile(lastTarget, target)) { routeFailures = 0; lastTarget = target; }
        Route route = map.routeFootprint(position, footprint(), Set.of(target), required, false, deadline);
        if (route != null) { routeFailures = 0; return route.firstAction() == null ? new Action("skip") : route.firstAction(); }
        diagnostics().count("route." + map.searchFailure());
        if (++routeFailures >= 5) requestRepair("route " + map.searchFailure());
        Route approach = map.approachFootprint(position, footprint(), target, deadline);
        return approach != null && approach.firstAction() != null ? approach.firstAction() : new Action("skip");
    }
    private void requestRepair(String reason) {
        if (build != null) build.needsRepair = true;
        if (job != null && observation.step - job.lastRepair >= LEASE) {
            job.lastRepair = observation.step;
            send(job.builder, job.token, "blocked", new Numeral(job.revision), new Numeral(job.index));
            diagnostics().event(observation.step, "deliveryBlocked", "assembly=" + job.token + " block=" + job.index + " reason=" + reason);
        }
    }

    private boolean taskActive(Observation.Task task) {
        return observation.taskDeadline(task) >= observation.step && observation.tasks.stream().anyMatch(t -> t.name().equals(task.name())
                && t.deadline() == task.deadline() && t.requirements().equals(task.requirements()));
    }
    private boolean matchesTask(Observation.Task task) {
        return blocks.size() == task.requirements().size() && task.requirements().stream().allMatch(r -> r.blockType().equals(blocks.get(r.offset()))
                && observation.attached.contains(r.offset()) && visibleBlock(observation, r.offset(), r.blockType()));
    }
    private MapSyncManager.Peer peer(String name, int age) { return owner.mapPeers(age).stream().filter(p -> p.name().equals(name)).findFirst().orElse(null); }
    private String entity(String name) {
        if (build != null && build.entities.containsKey(name)) return build.entities.get(name);
        MapSyncManager.Peer peer = peer(name, LEASE); return peer == null ? "" : peer.entity();
    }

    private void processInbox(boolean soloCarrying) {
        int size = inbox.size();
        while (size-- > 0) {
            Message message = inbox.removeFirst();
            if (!owner.isTeammate(message.sender()) || !owner.mapSimulation().equals(message.simulation())
                    || observation.step - message.step() > LEASE) continue;
            if (message.step() > observation.step) {
                // A peer may be one request ahead in the live scheduler. Keep that bounded future message.
                if (message.step() == observation.step + 1) inbox.addLast(message);
                continue;
            }
            try { process(message, soloCarrying); }
            catch (IllegalArgumentException | ClassCastException | IndexOutOfBoundsException ignored) { diagnostics().count("messages.invalid"); }
        }
    }

    private void process(Message m, boolean soloCarrying) {
        List<Parameter> p = m.data();
        switch (m.op()) {
            case "available" -> {
                Available previous = available.get(m.sender());
                Point block = point(p, 2);
                if (previous == null || previous.step() <= m.step()) available.put(m.sender(), new Available(m.step(), integer(p.get(0)) == 1, Observation.value(p.get(1)), block));
                return;
            }
            case "source" -> {
                Point dispenser = translated(m, point(p, 0)); int started = integer(p.get(2)); Source previous = sources.get(m.sender());
                if (dispenser != null && started >= 0 && started <= m.step() && (previous == null || previous.step() <= m.step())) sources.put(m.sender(), new Source(started, m.step(), dispenser));
                return;
            }
            case "unsource" -> { Source previous = sources.get(m.sender()); if (previous != null && previous.step() <= m.step()) sources.remove(m.sender()); return; }
            case "claim" -> { receiveClaim(m); return; }
            case "unclaim" -> { Claim c = claims.get(m.token()); if (c != null && c.sender().equals(m.sender()) && c.step() <= m.step()) claims.remove(m.token()); return; }
            case "offer" -> { accept(m, soloCarrying); return; }
            default -> { }
        }
        if (build != null && build.id.equals(m.token()) && build.crew().contains(m.sender()) && !p.isEmpty() && integer(p.get(0)) == build.revision) {
            switch (m.op()) {
                case "accepted" -> build.accepted.add(m.sender());
                case "rejected", "failed" -> { build.excluded.put(m.sender(), observation.step + LEASE); build.needsRepair = true; }
                case "pulse" -> {
                    int index = integer(p.get(1)), progress = integer(p.get(2)); Point block = point(p, 3);
                    if (build.assignments.stream().noneMatch(a -> a.index() == index && a.courier().equals(m.sender()))) break;
                    Report previous = build.reports.get(m.sender());
                    if (previous == null || previous.step() <= m.step()) {
                        if (previous == null || progress > previous.progress()) build.progress = observation.step;
                        build.reports.put(m.sender(), new Report(m.step(), progress, index, block.equals(Point.ZERO) ? null : block));
                    }
                }
                case "ready" -> { if (integer(p.get(1)) == build.index && build.current().courier().equals(m.sender())) build.ready = Math.max(build.ready, m.step()); }
                case "blocked" -> build.needsRepair = true;
                case "armed" -> { if (integer(p.get(1)) == build.index && integer(p.get(2)) == build.turn && build.current().courier().equals(m.sender())) build.armed = true; }
                case "released" -> {
                    if (integer(p.get(1)) != build.index || !build.current().courier().equals(m.sender())) break;
                    MapSyncManager.Peer helper = peer(m.sender(), 0);
                    if (build.connected && helper != null && helper.blocks() == 0) {
                        send(m.sender(), build.id, "free", new Numeral(build.revision), new Numeral(build.index));
                        int expected = build.current().arrival();
                        diagnostics().add("deliveryEstimateErrorTurns", observation.step - build.offered - expected);
                        diagnostics().event(observation.step, "deliveries", "assembly=" + build.id + " block=" + build.index
                                + " expectedTurns=" + expected + " actualTurns=" + (observation.step - build.offered));
                        build.index++; build.connected = build.armed = false; build.ready = build.turn = -1; build.progress = observation.step;
                    }
                }
                default -> { }
            }
        }
        if (job == null || !job.builder.equals(m.sender()) || !job.token.equals(m.token()) || p.isEmpty() || integer(p.get(0)) != job.revision) return;
        switch (m.op()) {
            case "commit", "pulse", "pause" -> {
                int active = integer(p.get(1));
                if (active < job.active || active > job.parts.size()) return;
                job.heartbeat = Math.max(job.heartbeat, m.step()); job.active = active;
                if (m.op().equals("commit")) job.committed = true;
                if (m.op().equals("pause")) job.turn = -1;
            }
            case "arm" -> {
                if (integer(p.get(1)) != job.index) return;
                int turn = integer(p.get(2)); MapSyncManager.Peer builder = peer(job.builder, 0);
                if (job.committed && turn > observation.step && turn <= observation.step + 2 && atDelivery()
                        && builder != null && !builder.deactivated() && map.sameTile(builder.position(), job.goal)) {
                    job.heartbeat = Math.max(job.heartbeat, m.step()); job.turn = turn;
                    send(job.builder, job.token, "armed", new Numeral(job.revision), new Numeral(job.index), new Numeral(turn));
                }
            }
            case "cancel" -> abort("builder cancelled");
            case "free" -> {
                if (integer(p.get(1)) != job.index || !job.detached) return;
                Point staging = job.assignment().staging();
                OptionalInt next = job.assignments.stream().filter(a -> a.index() > job.index && a.courier().equals(owner.getName())).mapToInt(AssemblyPlan.Assignment::index).min();
                if (next.isPresent()) { job.index = next.getAsInt(); job.connected = job.detached = false; job.turn = -1; job.progress = observation.step; }
                else { retired.put(job.token + "/revision/" + job.revision, observation.step + LEASE); job = null; yieldTarget = staging; retryAfter = observation.step + 3; }
            }
            default -> { }
        }
    }

    private void receiveClaim(Message m) {
        List<Parameter> p = m.data(); Point goal = translated(m, point(p, 0)); int radius = integer(p.get(2)), finish = integer(p.get(3));
        boolean committed = integer(p.get(4)) == 1;
        if (goal == null || radius <= 0 || radius > 32 || finish < m.step()) return;
        Claim previous = claims.get(m.token());
        if (previous != null && (!previous.sender().equals(m.sender()) || previous.step() > m.step())) return;
        claims.put(m.token(), new Claim(m.sender(), m.step(), goal, radius, finish, committed));
        if (build != null && !build.committed && map.distance(goal, build.plan.goal) <= radius + radius(build.plan.task)
                && (committed || finish < build.finish || finish == build.finish && m.token().compareTo(build.id) < 0)) finishBuild("better feasible site proposal");
    }

    private void offerCrew() {
        List<Parameter> parts = new ArrayList<>(), slots = new ArrayList<>();
        for (AssemblyPlan.Part part : build.plan.parts) parts.add(new Function("part", new Numeral(part.requirement().offset().x()),
                new Numeral(part.requirement().offset().y()), new Identifier(part.requirement().blockType()), new Numeral(part.parent().x()), new Numeral(part.parent().y())));
        for (AssemblyPlan.Assignment a : build.assignments) slots.add(new Function("slot", new Numeral(a.index()), new Identifier(a.courier()),
                delivery(a.delivery()), new Numeral(a.staging().x()), new Numeral(a.staging().y()), new Numeral(a.arrival())));
        for (String helper : build.crew()) if (!build.accepted.contains(helper)) send(helper, build.id, "offer",
                new Numeral(build.revision), new Identifier(build.plan.task.name()), new Numeral(build.plan.task.deadline()), xy(build.plan.goal),
                new Numeral(build.index), new Numeral(build.finish), new Function("parts", parts.toArray(Parameter[]::new)),
                new Function("slots", slots.toArray(Parameter[]::new)), delivery(build.base));
    }

    private void accept(Message m, boolean soloCarrying) {
        List<Parameter> p = m.data();
        if (p.size() != 10 || retired.containsKey(m.token()) || observation.step - m.step() > 2) return;
        int revision = integer(p.get(0)), active = integer(p.get(5)), finish = integer(p.get(6));
        if (retired.containsKey(m.token() + "/revision/" + revision)) return;
        if (job != null && job.token.equals(m.token()) && job.builder.equals(m.sender()) && revision == job.revision) {
            if (p.toString().equals(job.manifest)) send(m.sender(), m.token(), "accepted", new Numeral(revision));
            else send(m.sender(), m.token(), "rejected", new Numeral(revision));
            return;
        }
        Observation.Task task = observation.tasks.stream().filter(t -> t.name().equals(Observation.value(p.get(1))) && t.deadline() == integer(p.get(2))).findFirst().orElse(null);
        Point goal = translated(m, point(p, 3)); MapSyncManager.Peer builder = peer(m.sender(), 1);
        if (task == null || goal == null || builder == null || finish > observation.taskDeadline(task) || finish < observation.step || !capable(observation)) return;
        List<AssemblyPlan.Part> parts = new ArrayList<>(); Set<Point> remaining = new HashSet<>();
        for (Parameter parameter : function(p.get(7), "parts")) {
            List<Parameter> values = function(parameter, "part");
            Point target = point(values, 0), parent = point(values, 3); String type = Observation.value(values.get(2));
            if (values.size() != 5 || !remaining.add(target) || target.distance(parent) != 1 || !task.shape().contains(parent)
                    || task.requirements().stream().noneMatch(r -> r.offset().equals(target) && r.blockType().equals(type))) return;
            parts.add(new AssemblyPlan.Part(new Observation.Requirement(target, type), parent));
        }
        if (parts.isEmpty() || active < 0 || active >= parts.size() || parts.size() >= task.requirements().size()) return;
        Set<Point> built = new HashSet<>(task.shape()); built.removeAll(remaining);
        for (AssemblyPlan.Part part : parts) { if (!built.contains(part.parent())) return; built.add(part.requirement().offset()); }
        List<AssemblyPlan.Assignment> assignments = new ArrayList<>(); Set<Integer> indices = new HashSet<>(); int ownIndex = Integer.MAX_VALUE;
        for (Parameter parameter : function(p.get(8), "slots")) {
            List<Parameter> values = function(parameter, "slot"); int index = integer(values.get(0)); String courier = Observation.value(values.get(1));
            AssemblyPlan.Delivery delivery = readDelivery(m, values.get(2)); Point staging = translated(m, point(values, 3)); int arrival = integer(values.get(5));
            if (values.size() != 6 || index < 0 || index >= parts.size() || !indices.add(index) || !owner.isTeammate(courier)
                    || courier.equals(m.sender()) || delivery == null || staging == null || arrival < 0
                    || delivery.blockOffset().distance(Point.ZERO) != 1 || map.distance(delivery.pickup(), delivery.dispenser()) != 1
                    || !map.sameTile(delivery.destination().add(delivery.blockOffset()), goal.add(parts.get(index).requirement().offset()))) return;
            assignments.add(new AssemblyPlan.Assignment(index, courier, delivery, staging, arrival));
            if (index >= active && courier.equals(owner.getName())) ownIndex = Math.min(ownIndex, index);
        }
        if (indices.size() != parts.size() || ownIndex == Integer.MAX_VALUE) return;
        AssemblyPlan.Delivery base = readDelivery(m, p.get(9));
        Set<Point> builderParts = new HashSet<>(task.shape()); builderParts.removeAll(remaining);
        if (revision < 0 || base == null || base.blockOffset().distance(Point.ZERO) != 1
                || !builderParts.contains(base.blockOffset()) || !map.sameTile(base.destination(), goal)
                || map.distance(base.pickup(), base.dispenser()) != 1 || builderParts.size() > Math.max(1, builder.blocks())) return;
        for (AssemblyPlan.Assignment assignment : assignments) {
            if (assignment.index() < active) continue;
            String type = parts.get(assignment.index()).requirement().blockType();
            Point source = assignment.delivery().dispenser();
            Available stock = available.get(assignment.courier());
            boolean supplied = type.equals(map.dispenserType(source)) || map.collectionSources(type).stream().anyMatch(s -> map.sameTile(s, source));
            boolean held = assignment.courier().equals(owner.getName()) && blocks.size() == 1 && blocks.containsValue(type)
                    || stock != null && observation.step - stock.step() <= 2 && stock.stock().equals(type);
            if (!supplied && !held) {
                diagnostics().count("agreement.sourceChanged");
                send(m.sender(), m.token(), "rejected", new Numeral(revision)); return;
            }
        }
        boolean same = job != null && job.token.equals(m.token()) && job.builder.equals(m.sender()) && revision > job.revision && !job.connected;
        if (build != null && !build.committed && (finish < build.finish || finish == build.finish && m.token().compareTo(build.id) < 0)) finishBuild("join better feasible proposal");
        boolean usableStock = blocks.isEmpty() || blocks.size() == 1 && blocks.values().iterator().next().equals(parts.get(ownIndex).requirement().blockType());
        if (soloCarrying || build != null || job != null && !same || !usableStock || cleanupRoot != null) {
            diagnostics().count("agreement.unavailableOrIncompatibleStock");
            send(m.sender(), m.token(), "rejected", new Numeral(revision)); return;
        }
        job = new Job(m.token(), m.sender(), builder.entity(), revision, finish, task, goal, parts, assignments, ownIndex, active, observation.step);
        job.manifest = p.toString();
        salvageSince = -1;
        send(m.sender(), m.token(), "accepted", new Numeral(revision));
        diagnostics().event(observation.step, "agreementsAccepted", "assembly=" + job.token + " revision=" + revision + " block=" + ownIndex + " allAssignments=" + assignments.size());
    }

    private static Function delivery(AssemblyPlan.Delivery d) {
        return new Function("delivery", new Numeral(d.dispenser().x()), new Numeral(d.dispenser().y()), new Numeral(d.pickup().x()), new Numeral(d.pickup().y()),
                new Numeral(d.destination().x()), new Numeral(d.destination().y()), new Numeral(d.blockOffset().x()), new Numeral(d.blockOffset().y()), new Numeral(d.turns()));
    }
    private AssemblyPlan.Delivery readDelivery(Message m, Parameter parameter) {
        List<Parameter> p = function(parameter, "delivery");
        if (p.size() != 9) throw new IllegalArgumentException("delivery arity");
        Point dispenser = translated(m, point(p, 0)), pickup = translated(m, point(p, 2)), destination = translated(m, point(p, 4));
        return dispenser == null || pickup == null || destination == null ? null : new AssemblyPlan.Delivery(dispenser, pickup, destination, point(p, 6), integer(p.get(8)));
    }
    private static List<Parameter> function(Parameter parameter, String name) {
        if (!(parameter instanceof Function function) || !function.getName().equals(name)) throw new IllegalArgumentException("invalid " + name);
        return function.getParameters();
    }
    private Point translated(Message m, Point point) { return owner.localLocation(new MapSyncManager.Location(m.simulation(), m.sender(), point, m.step()), LEASE).orElse(null); }
    private void advertise(boolean free) {
        broadcast("", "available", new Numeral(free ? 1 : 0), new Identifier(blocks.size() == 1 ? blocks.values().iterator().next() : ""),
                xy(blocks.size() == 1 && directBlock != null ? directBlock : Point.ZERO));
    }
    private boolean badSite(Point p) { return badSites.keySet().stream().anyMatch(b -> map.sameTile(b, p)); }
    private static int radius(Observation.Task task) { return task.shape().stream().mapToInt(p -> p.distance(Point.ZERO)).max().orElse(1) + 1; }
    private void claim() { broadcast(build.id, "claim", xy(build.plan.goal), new Numeral(radius(build.plan.task)), new Numeral(Math.max(observation.step, build.finish)), new Numeral(build.committed ? 1 : 0)); }

    private void abort(String reason) {
        bank.reset();
        if (build != null) {
            if (build.connected) cleanupRoot = directBlock;
            finishBuild(reason);
        }
        if (job != null) {
            send(job.builder, job.token, "failed", new Numeral(job.revision));
            if (job.connected) cleanupRoot = directBlock;
            retired.put(job.token, observation.step + LEASE);
            diagnostics().event(observation.step, "cancel.courier", "assembly=" + job.token + " reason=" + reason + " retainedBlocks=" + blocks.size());
            job = null;
        }
        retryAfter = observation.step + LEASE;
        if (salvageSince < 0) salvageSince = observation.step;
    }
    private void finishBuild(String reason) {
        owner.turtles().releaseTaskSources(owner);
        for (String helper : build.crew()) send(helper, build.id, "cancel", new Numeral(build.revision));
        broadcast(build.id, "unclaim"); retired.put(build.id, observation.step + LEASE);
        if (!reason.equals("complete")) {
            badSites.put(build.plan.goal, observation.step + 12);
            diagnostics().event(observation.step, "cancel.builder", "assembly=" + build.id + " reason=" + reason + " retainedBlocks=" + blocks.size());
        } else diagnostics().event(observation.step, "completedBuilds", "assembly=" + build.id + " expectedFinish=" + build.finish);
        build = null;
    }

    private Action recover() {
        if (cleanupRoot != null) return releaseAction();
        if (blocks.isEmpty()) return null;
        if (!capable(observation)) { discard("role cannot reuse stock"); return releaseAction(); }
        if (salvageSince < 0) salvageSince = observation.step;
        if (observation.goalZones.contains(Point.ZERO)) {
            for (Observation.Task task : observation.tasks) if (observation.taskDeadline(task) >= observation.step && matchesTask(task)) {
                AssemblyPlan plan = AssemblyPlan.at(task, position, position, map.decisionView(2000), blocks, deadline);
                if (plan != null && plan.parts.isEmpty()) {
                    build = new Build(owner.getName() + "/" + (++sequence), plan, new AssemblyPlan.Schedule(List.of(), 0), observation.step);
                    diagnostics().add("reusedBlocks", blocks.size());
                    return builderAction();
                }
            }
        }
        if (blocks.size() == 1 && owner.retainAssemblyBlock(observation, directBlock, blocks.get(directBlock))) {
            blocks.clear(); directBlock = null; salvageSince = -1; return null;
        }
        boolean useful = observation.tasks.stream().filter(t -> observation.taskDeadline(t) > observation.step + 8)
                .anyMatch(t -> blocks.values().stream().allMatch(type -> t.requirements().stream().anyMatch(r -> r.blockType().equals(type))));
        if (useful && observation.step - salvageSince <= STALL) {
            startBuild();
            if (build != null) { diagnostics().add("reusedBlocks", blocks.size()); return builderAction(); }
            return new Action("skip"); // Available loaded workers can also accept a compatible courier assignment.
        }
        discard(useful ? "no feasible reuse before salvage limit" : "no compatible active task");
        return releaseAction();
    }
    private void discard(String reason) {
        cleanupRoot = directBlock;
        diagnostics().add("discardedBlocks", blocks.size());
        diagnostics().event(observation.step, "discard", "count=" + blocks.size() + " carryingTurns="
                + (salvageSince < 0 ? 0 : observation.step - salvageSince) + " reason=" + reason);
    }
    private Action releaseAction() { return cleanupRoot == null ? new Action("skip") : detach(cleanupRoot); }
    private static Action detach(Point offset) { return offset == null ? new Action("skip") : new Action("detach", new Identifier(Direction.toward(offset).name)); }
    private static Action connect(String entity, Point offset) { return new Action("connect", new Identifier(entity), new Numeral(offset.x()), new Numeral(offset.y())); }
    private static int integer(Parameter p) { return Integer.parseInt(Observation.value(p)); }
    private static Point point(List<Parameter> p, int index) { return new Point(integer(p.get(index)), integer(p.get(index + 1))); }
    private static ParameterList xy(Point p) { return new ParameterList(new Numeral(p.x()), new Numeral(p.y())); }
    private Percept message(String token, String op, Parameter... data) {
        List<Parameter> flat = new ArrayList<>();
        for (Parameter parameter : data) { if (parameter instanceof ParameterList list) list.forEach(flat::add); else flat.add(parameter); }
        return new Percept("assembly", new Identifier(owner.mapSimulation()), new Numeral(observation.step), new Identifier(token), new Identifier(op), new ParameterList(flat));
    }
    private void send(String to, String token, String op, Parameter... data) { owner.sendMessage(message(token, op, data), to, owner.getName()); }
    private void broadcast(String token, String op, Parameter... data) { owner.broadcast(message(token, op, data), owner.getName()); }
}
