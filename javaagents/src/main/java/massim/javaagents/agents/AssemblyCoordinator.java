package massim.javaagents.agents;

import eis.iilang.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Per-worker, leased master/courier protocol over the verified map-team mailbox. */
final class AssemblyCoordinator {
    private static final int LEASE = 8;
    private static final int STALL = 18;
    private static final Set<String> ACTIONS = Set.of("request", "attach", "detach", "rotate", "connect", "submit");
    private record Message(String sender, String simulation, int step, String token, String op, List<Parameter> data) {}
    private record Available(int step, boolean free) {}
    private record Claim(String sender, int step, Point goal, int radius) {}
    private record Source(int started, int step, Point dispenser) {}
    private record Courier(MapSyncManager.Peer peer, AssemblyPlan.Delivery delivery) {}

    private static final class Build {
        final String id;
        final AssemblyPlan plan;
        int index, offered, ready = -1, turn = -1, progress, remoteProgress = -1;
        String partner, entity;
        AssemblyPlan.Delivery delivery;
        boolean accepted, armed, connected, completed;
        Build(String id, AssemblyPlan plan, int step) { this.id = id; this.plan = plan; progress = step; }
        String token() { return id + "/" + index; }
        AssemblyPlan.Part part() { return plan.parts.get(index); }
    }

    private static final class Job {
        final String token, builder, entity;
        final Observation.Task task;
        final Observation.Requirement requirement;
        final Point goal, parent;
        final AssemblyPlan.Delivery delivery;
        int heartbeat, progress, turn = -1;
        boolean connected, detached;
        Job(String token, String builder, String entity, Observation.Task task, Observation.Requirement requirement,
            Point goal, Point parent, AssemblyPlan.Delivery delivery, int step) {
            this.token = token; this.builder = builder; this.entity = entity; this.task = task;
            this.requirement = requirement; this.goal = goal; this.parent = parent; this.delivery = delivery;
            heartbeat = progress = step;
        }
    }

    private final MukkiAgent owner;
    private final LocalMap map;
    private final BankCollection bank;
    private final Deque<Message> inbox = new ArrayDeque<>();
    private final Map<String, Available> available = new HashMap<>();
    private final Map<String, Claim> claims = new HashMap<>();
    private final Map<String, Source> sources = new HashMap<>();
    private final Map<Point, Integer> badSites = new HashMap<>();
    // Ownership is established only by our own successful attach/connect actions.
    private final Map<Point, String> blocks = new LinkedHashMap<>();
    private Build build;
    private Job job;
    private Point directBlock;
    private Point cleanupRoot;
    private Source pickup;
    private AssemblyPlan.Delivery alternatePickup;
    private Observation observation;
    private Point position;
    private long deadline;
    private int sequence, retryAfter;
    private boolean lost;

    AssemblyCoordinator(MukkiAgent owner, LocalMap map) { this.owner = owner; this.map = map; bank = new BankCollection(owner); }
    Set<Point> footprint() { return Set.copyOf(blocks.keySet()); }
    boolean busy() { return build != null || job != null || !blocks.isEmpty(); }
    String state() { return build != null ? "BUILD/" + build.index : job != null ? "COURIER" : "RELEASE"; }

    void reset() {
        bank.reset();
        inbox.clear(); available.clear(); claims.clear(); sources.clear(); badSites.clear(); blocks.clear();
        build = null; job = null; directBlock = cleanupRoot = null; observation = null;
        pickup = null;
        alternatePickup = null;
        retryAfter = sequence = 0; lost = false;
    }

    void receive(Percept percept, String sender) {
        bank.receive(percept, sender);
        if (!percept.getName().equals("assembly") || !owner.isTeammate(sender)) return;
        try {
            List<Parameter> p = percept.getParameters();
            if (p.size() != 5 || !(p.get(4) instanceof ParameterList data) || inbox.size() >= 256) return;
            List<Parameter> parameters = new ArrayList<>();
            data.forEach(parameters::add);
            inbox.addLast(new Message(sender, Observation.value(p.get(0)), integer(p.get(1)),
                    Observation.value(p.get(2)), Observation.value(p.get(3)), List.copyOf(parameters)));
        } catch (IllegalArgumentException | ClassCastException ignored) { }
    }

    void reconcile(Observation current, Action previous) {
        if (previous != null && previous.getName().equals(current.lastAction)
                && previous.getParameters().stream().map(Observation::value).toList().equals(current.lastParams)) {
            boolean success = current.lastResult.equals("success");
            if (success) {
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
                        Observation.Requirement requirement = build != null ? build.plan.root : job != null ? job.requirement : null;
                        Point offset = Arrays.stream(Direction.values()).filter(d -> d.name.equals(current.lastParams.get(0)))
                                .map(d -> d.offset).findFirst().orElse(null);
                        if (requirement != null && offset != null && current.attached.contains(offset)
                                && current.blockAt(offset, requirement.blockType())) {
                            blocks.put(offset, requirement.blockType());
                            directBlock = offset;
                            progress(current.step);
                        }
                    }
                    case "connect" -> {
                        if (build != null && build.partner != null && current.lastParams.get(0).equals(build.entity)) {
                            Observation.Requirement requirement = build.part().requirement();
                            Point target = requirement.offset();
                            if (current.attached.contains(target) && visibleBlock(current, target, requirement.blockType())) {
                                blocks.put(target, requirement.blockType());
                                build.connected = true;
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
        }
        if (blocks.entrySet().removeIf(e -> !current.attached.contains(e.getKey())
                || !visibleBlock(current, e.getKey(), e.getValue()))) lost = true;
        if (directBlock != null && !blocks.containsKey(directBlock)) {
            // Losing the sole agent-to-block edge also loses every indirect block.
            blocks.clear(); directBlock = cleanupRoot = null;
        }
    }

    private static boolean visibleBlock(Observation current, Point offset, String type) {
        return offset.distance(Point.ZERO) > current.vision() || current.blockAt(offset, type);
    }

    private void progress(int step) {
        if (build != null) build.progress = step;
        if (job != null) job.progress = step;
    }

    /** Null leaves the worker's solo policy in charge. */
    Action choose(Observation current, Point currentPosition, long planningDeadline, boolean soloCarrying) {
        observation = current; position = currentPosition; deadline = planningDeadline;
        if (!blocks.isEmpty()) { bank.collected(); alternatePickup = null; }
        processInbox(soloCarrying);
        available.entrySet().removeIf(e -> !owner.isTeammate(e.getKey()) || current.step - e.getValue().step() > LEASE);
        claims.entrySet().removeIf(e -> !owner.isTeammate(e.getValue().sender()) || current.step - e.getValue().step() > LEASE);
        sources.entrySet().removeIf(e -> !owner.isTeammate(e.getKey()) || current.step - e.getValue().step() > 3);
        if (pickup != null && (soloCarrying || !blocks.isEmpty() || current.step - pickup.step() > 1)) {
            broadcast("", "unsource"); pickup = null;
        }
        badSites.entrySet().removeIf(e -> e.getValue() <= current.step);
        boolean danger = current.deactivated || map.markedFootprint(position, footprint());
        if (busy() && (danger || lost)) abort(danger ? "hazard/deactivated" : "lost block");
        lost = false;
        advertise(!busy() && !soloCarrying && capable(current));
        if (current.deactivated) return busy() ? new Action("skip") : null;
        if (blocks.isEmpty()) cleanupRoot = null;
        if (cleanupRoot != null) return detach(cleanupRoot);
        if (!blocks.isEmpty() && build == null && job == null) {
            cleanupRoot = blocks.keySet().stream().filter(p -> p.distance(Point.ZERO) == 1).findFirst().orElse(null);
            if (cleanupRoot != null) return detach(cleanupRoot);
            blocks.clear(); // Loss of the only direct attachment disconnects the remaining graph.
        }
        if (build != null) return builderAction();
        if (job != null) return courierAction();
        if (!soloCarrying && !danger && capable(current) && current.step >= retryAfter) {
            startBuild();
            if (build != null) return builderAction();
        }
        return null;
    }

    private static boolean capable(Observation current) {
        Observation.RoleInfo role = current.roles.get(current.role);
        return !current.deactivated && current.energy > 0 && role != null
                && role.actions().containsAll(ACTIONS) && role.speed(1) > 0;
    }

    private boolean free(MapSyncManager.Peer peer) {
        Available state = available.get(peer.name());
        return map.banks().stream().noneMatch(b -> b.owner().equals(peer.name()))
                && state != null && state.free() && observation.step - state.step() <= 2 && !peer.deactivated()
                && peer.blocks() == 0 && peer.energy() > 0 && peer.movementSpeed() > 0 && peer.actions().containsAll(ACTIONS);
    }

    private void startBuild() {
        List<MapSyncManager.Peer> peers = owner.mapPeers(0).stream().filter(this::free).toList();
        if (peers.isEmpty() || map.goals().isEmpty()) return;
        int proximity = map.goals().stream().mapToInt(p -> map.distance(position, p)).min().orElse(Integer.MAX_VALUE);
        // Each available worker reaches the same election using fresh, aligned positions.
        for (MapSyncManager.Peer peer : peers) {
            int distance = map.goals().stream().mapToInt(p -> map.distance(peer.position(), p)).min().orElse(Integer.MAX_VALUE);
            if (distance < proximity || distance == proximity && peer.name().compareTo(owner.getName()) < 0) return;
        }
        List<Observation.Task> tasks = observation.tasks.stream().filter(t -> t.requirements().size() > 1
                        && observation.taskDeadline(t) >= observation.step + 12
                        && t.requirements().stream().allMatch(r -> !map.dispensers(r.blockType()).isEmpty()))
                .sorted(Comparator.comparingInt((Observation.Task t) -> t.requirements().size())
                        .thenComparing(Comparator.comparingInt(Observation.Task::reward).reversed())
                        .thenComparing(Observation.Task::name)).toList();
        List<Point> goals = map.goals().stream().filter(p -> badSites.keySet().stream().noneMatch(b -> map.sameTile(b, p)))
                .sorted(Comparator.comparingInt((Point p) -> map.distance(position, p)).thenComparingInt(Point::x)
                        .thenComparingInt(Point::y)).limit(8).toList();
        for (Observation.Task task : tasks) {
            for (Point goal : goals) {
                if (System.nanoTime() >= deadline) return;
                int radius = task.shape().stream().mapToInt(p -> p.distance(Point.ZERO)).max().orElse(1) + 1;
                if (claims.values().stream().anyMatch(c -> map.distance(c.goal(), goal) <= radius + c.radius())) continue;
                AssemblyPlan plan = AssemblyPlan.at(task, goal, position, map, deadline);
                if (plan == null) continue;
                Build candidate = new Build(owner.getName() + "/" + (++sequence), plan, observation.step);
                Courier courier = selectCourier(candidate, peers);
                if (courier == null) continue;
                build = candidate;
                claim();
                offer(courier);
                owner.say("assembly=" + build.id + " builder task=" + task.name() + " goal=" + goal);
                return;
            }
        }
    }

    private Courier selectCourier(Build candidate, List<MapSyncManager.Peer> peers) {
        AssemblyPlan.Part part = candidate.part();
        Set<Point> occupied = new HashSet<>(Set.of(Point.ZERO, candidate.plan.root.offset()));
        for (int i = 0; i < candidate.index; i++) occupied.add(candidate.plan.parts.get(i).requirement().offset());
        Courier best = null;
        for (MapSyncManager.Peer peer : peers.stream().sorted(Comparator.comparing(MapSyncManager.Peer::name)).toList()) {
            LocalMap courierMap = map.forPeer(peer.position(), Set.of());
            courierMap.blockForPlanning(occupied.stream().map(candidate.plan.goal::add).toList());
            for (Direction side : Direction.values()) {
                if (System.nanoTime() >= deadline) return best;
                Point standing = part.requirement().offset().subtract(side.offset);
                if (occupied.contains(standing)) continue;
                Point destination = candidate.plan.goal.add(standing);
                if (!courierMap.fits(destination, side.offset, false)) continue;
                AssemblyPlan.Delivery delivery = AssemblyPlan.delivery(courierMap, peer.position(), part.requirement().blockType(),
                        destination, side.offset, deadline);
                if (delivery == null) continue;
                int first = Math.max(candidate.index == 0 ? candidate.plan.base.turns() : 0, delivery.turns());
                int remaining = candidate.plan.parts.size() - candidate.index;
                // Include handshake, detach, submission, future courier trips, and failure margin.
                int estimate = first + 7 + Math.max(0, remaining - 1) * (delivery.turns() + 7);
                if (observation.step + estimate > observation.taskDeadline(candidate.plan.task)) continue;
                if (best == null || delivery.turns() < best.delivery().turns()) best = new Courier(peer, delivery);
            }
        }
        return best;
    }

    private void offer(Courier courier) {
        build.partner = courier.peer().name(); build.entity = courier.peer().entity(); build.delivery = courier.delivery();
        build.offered = observation.step; build.ready = build.turn = -1;
        build.remoteProgress = -1;
        build.accepted = build.armed = build.connected = false;
        AssemblyPlan.Part part = build.part();
        send(build.partner, build.token(), "offer", new Identifier(build.plan.task.name()),
                xy(part.requirement().offset()), xy(part.parent()), xy(build.plan.goal), xy(build.delivery.dispenser()),
                xy(build.delivery.pickup()), xy(build.delivery.destination()), xy(build.delivery.blockOffset()));
    }

    private Action builderAction() {
        if (build.completed) { finishBuild("complete"); return null; }
        if (!capable(observation) || !taskActive(build.plan.task) || observation.step - build.progress > STALL) {
            abort("task expired or stalled"); return releaseAction();
        }
        claim();
        if (build.partner != null) {
            MapSyncManager.Peer peer = peer(build.partner, 2);
            if (peer == null || peer.deactivated() || !peer.actions().containsAll(ACTIONS)
                    || observation.step - build.offered > LEASE && !build.accepted) {
                abort("helper unavailable"); return releaseAction();
            }
            send(build.partner, build.token(), "pulse");
        }
        if (build.index == build.plan.parts.size()) {
            if (!blocks.keySet().equals(build.plan.task.shape())) { abort("incomplete structure"); return releaseAction(); }
            if (!observation.goalZones.contains(Point.ZERO)) { abort("goal moved"); return releaseAction(); }
            if (!matchesTask(build.plan.task)) { abort("incorrect structure"); return releaseAction(); }
            return new Action("submit", new Identifier(build.plan.task.name()));
        }
        if (build.partner == null) {
            Courier courier = selectCourier(build, owner.mapPeers(0).stream().filter(this::free).toList());
            if (courier != null) offer(courier);
        }
        if (blocks.isEmpty()) return acquire(build.plan.base, build.plan.root.blockType());
        if (blocks.size() == 1 && build.index == 0 && (!map.sameTile(position, build.plan.goal)
                || !blocks.containsKey(build.plan.root.offset()))) {
            return route(build.plan.base.destination(), Set.of(build.plan.root.offset()));
        }
        if (!map.sameTile(position, build.plan.goal) || !observation.goalZones.contains(Point.ZERO)) {
            abort("rendezvous/goal changed"); return releaseAction();
        }
        if (build.connected) return new Action("skip"); // The helper must confirm its successful detach.
        if (build.partner == null || !build.accepted) return new Action("skip");
        if (!helperReady()) {
            if (build.turn >= observation.step) { abort("rendezvous changed during connect"); return releaseAction(); }
            return new Action("skip");
        }
        if (build.turn < observation.step) {
            build.turn = observation.step + 2; build.armed = false;
            send(build.partner, build.token(), "arm", new Numeral(build.turn));
        }
        if (build.turn == observation.step && build.armed) {
            return connect(build.entity, build.part().parent());
        }
        return new Action("skip");
    }

    private boolean helperReady() {
        MapSyncManager.Peer peer = peer(build.partner, 0);
        Point target = build.part().requirement().offset();
        return build.ready >= observation.step - 2 && peer != null && peer.blocks() == 1
                && map.sameTile(peer.position(), build.delivery.destination())
                && visibleBlock(observation, target, build.part().requirement().blockType());
    }

    private Action courierAction() {
        if (!capable(observation) || !taskActive(job.task) || observation.step - job.heartbeat > LEASE
                || observation.step - job.progress > STALL || peer(job.builder, 2) == null) {
            abort("builder unavailable or delivery expired"); return releaseAction();
        }
        send(job.builder, job.token, "pulse", new Numeral(job.progress));
        if (job.detached) { send(job.builder, job.token, "released"); return new Action("skip"); }
        if (job.connected) return detach(job.delivery.blockOffset());
        if (blocks.isEmpty()) return acquire(job.delivery, job.requirement.blockType());
        if (!atDelivery()) return route(job.delivery.destination(), Set.of(job.delivery.blockOffset()));
        send(job.builder, job.token, "ready");
        if (job.turn == observation.step) return connect(job.entity, job.delivery.blockOffset());
        if (job.turn < observation.step) job.turn = -1;
        return new Action("skip");
    }

    private boolean atDelivery() {
        return map.sameTile(position, job.delivery.destination()) && blocks.keySet().equals(Set.of(job.delivery.blockOffset()));
    }

    private Action acquire(AssemblyPlan.Delivery delivery, String type) {
        if (alternatePickup != null && map.sameTile(alternatePickup.destination(), delivery.destination())) delivery = alternatePickup;
        Point source = delivery.dispenser();
        if (bank.failed(observation.step) || !bank.pending(map, source)
                && map.collectionSources(type).stream().noneMatch(p -> map.sameTile(p, source))) {
            bank.reset();
            alternatePickup = AssemblyPlan.delivery(map, position, type, delivery.destination(), delivery.blockOffset(), deadline);
            if (alternatePickup == null) return new Action("skip");
            delivery = alternatePickup;
        }
        owner.turtles().collecting(owner, delivery.dispenser());
        Action donation = bank.acquire(observation, map, position, delivery.dispenser());
        if (donation != null) return donation;
        if (!map.sameTile(position, delivery.pickup())) return route(delivery.pickup(), null);
        if (!reservePickup(delivery.dispenser())) return new Action("skip");
        Point offset = map.relative(position, delivery.dispenser());
        if (offset.distance(Point.ZERO) != 1) { abort("invalid pickup"); return releaseAction(); }
        if (observation.blockAt(offset, type)) {
            if (observation.attached.contains(offset)) return new Action("skip");
            return new Action("attach", new Identifier(Direction.toward(offset).name));
        }
        return new Action("request", new Identifier(Direction.toward(offset).name));
    }

    /** Serialize pickups with assembly and solo workers; simultaneous friendly attaches can join agents accidentally. */
    boolean reservePickup(Point dispenser) {
        if (owner.mapTeamMembers().size() < 2) return true;
        if (pickup == null || !map.sameTile(pickup.dispenser(), dispenser)) pickup = new Source(observation.step, observation.step, dispenser);
        pickup = new Source(pickup.started(), observation.step, dispenser);
        broadcast("", "source", xy(dispenser), new Numeral(pickup.started()));
        if (pickup.started() == observation.step) return false; // Let same-turn contenders see the reservation.
        for (var entry : sources.entrySet()) {
            Source other = entry.getValue();
            if (map.sameTile(other.dispenser(), dispenser) && (other.started() < pickup.started()
                    || other.started() == pickup.started() && entry.getKey().compareTo(owner.getName()) < 0)) return false;
        }
        return true;
    }

    private Action route(Point target, Set<Point> required) {
        Route route = map.routeFootprint(position, footprint(), Set.of(target), required, false, deadline);
        return route == null || route.firstAction() == null ? new Action("skip") : route.firstAction();
    }

    private boolean taskActive(Observation.Task task) {
        return task.deadline() >= observation.step && observation.tasks.stream()
                .anyMatch(t -> t.name().equals(task.name()) && t.deadline() == task.deadline()
                        && t.requirements().equals(task.requirements()));
    }

    private boolean matchesTask(Observation.Task task) {
        return task.requirements().stream().allMatch(r -> r.blockType().equals(blocks.get(r.offset()))
                && observation.attached.contains(r.offset()) && visibleBlock(observation, r.offset(), r.blockType()));
    }

    private MapSyncManager.Peer peer(String name, int age) {
        return owner.mapPeers(age).stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
    }

    private void processInbox(boolean soloCarrying) {
        while (!inbox.isEmpty()) {
            Message message = inbox.removeFirst();
            if (!owner.isTeammate(message.sender()) || !owner.mapSimulation().equals(message.simulation())
                    || message.step() > observation.step || observation.step - message.step() > LEASE) continue;
            try { process(message, soloCarrying); }
            catch (IllegalArgumentException | ClassCastException | IndexOutOfBoundsException ignored) {
                // Malformed or obsolete messages cannot establish a commitment or ownership.
            }
        }
    }

    private void process(Message m, boolean soloCarrying) {
        List<Parameter> p = m.data();
        if (m.op().equals("available")) {
            Available previous = available.get(m.sender());
            if (previous == null || previous.step() <= m.step()) available.put(m.sender(), new Available(m.step(), integer(p.get(0)) == 1));
            return;
        }
        if (m.op().equals("source")) {
            Point dispenser = translated(m, point(p, 0));
            int started = integer(p.get(2));
            Source previous = sources.get(m.sender());
            if (dispenser != null && started >= 0 && started <= m.step() && (previous == null || previous.step() <= m.step())) {
                sources.put(m.sender(), new Source(started, m.step(), dispenser));
            }
            return;
        }
        if (m.op().equals("unsource")) { sources.remove(m.sender()); return; }
        if (m.op().equals("claim")) {
            Point goal = translated(m, point(p, 0));
            int radius = integer(p.get(2));
            if (goal != null && radius > 0 && radius <= 32) {
                Claim previous = claims.get(m.token());
                if (previous == null || previous.step() <= m.step()) claims.put(m.token(), new Claim(m.sender(), m.step(), goal, radius));
                if (build != null && !m.sender().equals(owner.getName()) && m.token().compareTo(build.id) < 0
                        && map.distance(goal, build.plan.goal) <= radius + radius(build.plan.task)) abort("competing site claim");
            }
            return;
        }
        if (m.op().equals("unclaim")) {
            Claim claim = claims.get(m.token());
            if (claim != null && claim.sender().equals(m.sender())) claims.remove(m.token());
            return;
        }
        if (m.op().equals("offer")) { accept(m, soloCarrying); return; }
        if (build != null && build.partner != null && m.sender().equals(build.partner) && m.token().equals(build.token())) {
            switch (m.op()) {
                case "accepted" -> { build.accepted = true; build.progress = observation.step; }
                case "rejected", "failed" -> abort("helper rejected/failed");
                case "ready" -> build.ready = Math.max(build.ready, m.step());
                case "pulse" -> {
                    int progress = integer(p.get(0));
                    if (progress > build.remoteProgress) {
                        build.remoteProgress = progress;
                        build.progress = observation.step;
                    }
                }
                case "armed" -> { if (integer(p.get(0)) == build.turn) build.armed = true; }
                case "released" -> {
                    MapSyncManager.Peer peer = peer(build.partner, 0);
                    if (build.connected && peer != null && peer.blocks() == 0) {
                        send(build.partner, build.token(), "free");
                        build.partner = build.entity = null;
                        build.index++; build.connected = build.accepted = false;
                        build.progress = observation.step;
                    }
                }
                default -> { }
            }
        }
        if (job != null && m.sender().equals(job.builder) && m.token().equals(job.token)) {
            job.heartbeat = Math.max(job.heartbeat, m.step());
            switch (m.op()) {
                case "arm" -> {
                    int turn = integer(p.get(0));
                    MapSyncManager.Peer builder = peer(job.builder, 0);
                    if (turn > observation.step && turn <= observation.step + 2 && atDelivery()
                            && builder != null && !builder.deactivated() && map.sameTile(builder.position(), job.goal)) {
                        job.turn = turn;
                        send(job.builder, job.token, "armed", new Numeral(turn));
                    }
                }
                case "cancel" -> abort("builder cancelled");
                case "free" -> { if (job.detached) job = null; }
                default -> { }
            }
        }
    }

    private void accept(Message m, boolean soloCarrying) {
        if (job != null && job.token.equals(m.token()) && job.builder.equals(m.sender())) {
            send(m.sender(), m.token(), "accepted"); return;
        }
        if (busy() || soloCarrying || !capable(observation) || observation.step - m.step() > 2) {
            send(m.sender(), m.token(), "rejected"); return;
        }
        List<Parameter> p = m.data();
        if (p.size() != 15) return;
        Observation.Task task = observation.tasks.stream().filter(t -> t.name().equals(Observation.value(p.get(0))))
                .findFirst().orElse(null);
        Point target = point(p, 1), parent = point(p, 3);
        Point goal = translated(m, point(p, 5)), dispenser = translated(m, point(p, 7));
        Point pickup = translated(m, point(p, 9)), destination = translated(m, point(p, 11)), offset = point(p, 13);
        MapSyncManager.Peer builder = peer(m.sender(), 1);
        if (task == null || observation.taskDeadline(task) < observation.step + 5 || builder == null || goal == null
                || dispenser == null || pickup == null || destination == null || offset.distance(Point.ZERO) != 1
                || target.distance(parent) != 1 || !task.shape().contains(parent)
                || !map.sameTile(destination.add(offset), goal.add(target)) || map.distance(pickup, dispenser) != 1) return;
        Observation.Requirement requirement = task.requirements().stream().filter(r -> r.offset().equals(target)).findFirst().orElse(null);
        if (requirement == null || !requirement.blockType().equals(map.dispenserType(dispenser))) return;
        job = new Job(m.token(), m.sender(), builder.entity(), task, requirement, goal, parent,
                new AssemblyPlan.Delivery(dispenser, pickup, destination, offset, 0), observation.step);
        send(m.sender(), m.token(), "accepted");
        owner.say("assembly=" + job.token + " courier for=" + job.builder + " type=" + requirement.blockType());
    }

    private Point translated(Message m, Point point) {
        return owner.localLocation(new MapSyncManager.Location(m.simulation(), m.sender(), point, m.step()), LEASE).orElse(null);
    }

    private void advertise(boolean free) { broadcast("", "available", new Numeral(free ? 1 : 0)); }
    private static int radius(Observation.Task task) {
        return task.shape().stream().mapToInt(p -> p.distance(Point.ZERO)).max().orElse(1) + 1;
    }
    private void claim() { broadcast(build.id, "claim", xy(build.plan.goal), new Numeral(radius(build.plan.task))); }

    private void abort(String reason) {
        bank.reset(); alternatePickup = null;
        if (build != null) finishBuild(reason);
        if (job != null) {
            send(job.builder, job.token, "failed");
            cleanupRoot = directBlock;
            owner.say("assembly=" + job.token + " release reason=" + reason);
            job = null;
        }
        retryAfter = observation.step + 8;
    }

    private void finishBuild(String reason) {
        if (build.partner != null) send(build.partner, build.token(), "cancel");
        broadcast(build.id, "unclaim");
        if (!blocks.isEmpty()) cleanupRoot = directBlock;
        if (!reason.equals("complete")) badSites.put(build.plan.goal, observation.step + 30);
        owner.say("assembly=" + build.id + " finish reason=" + reason);
        build = null;
    }

    private Action releaseAction() { return cleanupRoot == null ? new Action("skip") : detach(cleanupRoot); }
    private static Action detach(Point offset) {
        return new Action("detach", new Identifier(Direction.toward(offset).name));
    }
    private static Action connect(String entity, Point offset) {
        return new Action("connect", new Identifier(entity), new Numeral(offset.x()), new Numeral(offset.y()));
    }
    private static int integer(Parameter p) { return Integer.parseInt(Observation.value(p)); }
    private static Point point(List<Parameter> p, int index) { return new Point(integer(p.get(index)), integer(p.get(index + 1))); }
    private static ParameterList xy(Point p) { return new ParameterList(new Numeral(p.x()), new Numeral(p.y())); }

    private Percept message(String token, String op, Parameter... data) {
        List<Parameter> flat = new ArrayList<>();
        for (Parameter parameter : data) {
            if (parameter instanceof ParameterList list) list.forEach(flat::add);
            else flat.add(parameter);
        }
        return new Percept("assembly", new Identifier(owner.mapSimulation()), new Numeral(observation.step),
                new Identifier(token), new Identifier(op), new ParameterList(flat));
    }
    private void send(String to, String token, String op, Parameter... data) {
        owner.sendMessage(message(token, op, data), to, owner.getName());
    }
    private void broadcast(String token, String op, Parameter... data) {
        owner.broadcast(message(token, op, data), owner.getName());
    }
}
