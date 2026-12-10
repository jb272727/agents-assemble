package massim.javaagents.agents;

import eis.iilang.*;
import org.json.JSONObject;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Mail-service scoped coordination. Every read translates a fresh, verified map-team location. */
public final class TurtleTeam {
    record Band(int usual, int cap, int dedicated) {}
    record Bank(String owner, Point target, Point position, String type, Set<Point> shell,
                Point donation, String customer, boolean ready, int waitTurns, boolean dynamic, int step) {}
    private record Report(MapSyncManager.Location location, Bank bank) {}
    private record Traffic(MapSyncManager.Location location, int enemy, int friendly) {}
    private record Customer(MapSyncManager.Location location, String bank) {}
    private final MapSyncManager maps;
    private final Map<String, Report> reports = new LinkedHashMap<>();
    private final Map<String, Traffic> traffic = new HashMap<>();
    private final Map<String, Customer> customers = new HashMap<>();
    private final Map<String, MapSyncManager.Location> collectionIntents = new HashMap<>();
    private final Map<String, List<MapSyncManager.Location>> taskSources = new HashMap<>();
    record Distress(MapSyncManager.Location turtle, Point attacker, int energy, int window, boolean attacked) {}
    private final Map<String, Distress> calls = new HashMap<>();
    private final Map<String, String> helpers = new HashMap<>();
    private int adjacentDamage = 0, recharge = 0;
    // No dispenser counts are exposed by the wire protocol. Unknown bounds use the
    // conservative plentiful band until a runner supplies its actual announcement.
    private int upperBound = 12;
    private TurtlePolicy policy = TurtlePolicy.fromJSON(new JSONObject());
    private LiveTurtlePolicy livePolicy = new LiveTurtlePolicy(new JSONObject());
    private final Map<String, LiveMatchProfile> profiles = new HashMap<>();
    private final Map<String, String> lastAllocation = new HashMap<>();
    private int capOverride = -1;
    private record EnemyUse(MapSyncManager.Location location) {}
    private final Deque<EnemyUse> enemyUses = new ArrayDeque<>();

    public TurtleTeam(MapSyncManager maps) { this.maps = maps; }
    public void configureDispenserUpperBound(int bound) { upperBound = bound; }
    public void configurePolicy(JSONObject settings) {
        policy = TurtlePolicy.fromJSON(settings);
        livePolicy = new LiveTurtlePolicy(settings.optJSONObject("live-adaptation", new JSONObject()));
    }
    public void dynamicCap(int cap) {
        if (cap < -1 || cap > 4) throw new IllegalArgumentException("Dynamic cap must be -1 or 0..4");
        capOverride = cap;
    }
    TurtlePolicy policy() { return policy; }
    int activeCap() {
        if (livePolicy.enabled) return livePolicy.maximumCap(capOverride);
        if (upperBound < policy.minimumDispenserUpperBound()) return 0;
        return capOverride >= 0 ? capOverride : policy.maximumActive() >= 0 ? policy.maximumActive() : band().cap();
    }
    int desiredActive() { return capOverride >= 0 || policy.maximumActive() >= 0 ? activeCap() : band().usual(); }
    public void configureDamage(int damage, int stepRecharge) { adjacentDamage = damage; recharge = stepRecharge; }
    static Band band(int upper) {
        return upper <= 3 ? new Band(4, 5, 2) : upper == 4 ? new Band(2, 3, 1)
                : upper <= 8 ? new Band(2, 3, 1) : new Band(2, 2, 0);
    }
    Band band() { return band(upperBound); }

    private LiveMatchProfile profile(Agent owner, Observation observation, LocalMap map) {
        profiles.entrySet().removeIf(e -> !e.getValue().simulation.equals(maps.simulation(e.getKey())));
        LiveMatchProfile profile = profiles.computeIfAbsent(owner.getName(), ignored -> new LiveMatchProfile(owner.mapSimulation()));
        profile.observe(observation, map, owner.mapDimensions());
        return profile;
    }

    LiveTurtlePolicy.Allocation allocation(Agent owner, Observation observation, LocalMap map) {
        if (!livePolicy.enabled) return new LiveTurtlePolicy.Allocation(policy, activeCap(), desiredActive(),
                observation.remainingTurns(), 0, false, activeCap() > 0, "fixed profile");
        LiveMatchProfile profile = profile(owner, observation, map);
        int alive = observation.deactivated ? 0 : 1;
        alive += (int) owner.mapPeers(0).stream().filter(p -> !p.deactivated() && p.energy() > 0).count();
        LiveTurtlePolicy.Allocation allocation = livePolicy.allocate(profile, observation, policy, alive, capOverride);
        String key = profile.simulation + "/" + allocation.teamCap() + "/" + allocation.groupCap() + "/" + allocation.reason();
        if (!key.equals(lastAllocation.put(owner.getName(), key)))
            owner.say("live-turtle-policy=" + allocation.describe() + " profile=" + profile.describe());
        return allocation;
    }

    JSONObject liveProfile(Agent owner) {
        LiveMatchProfile profile = profiles.get(owner.getName());
        return profile == null || !profile.simulation.equals(owner.mapSimulation()) ? new JSONObject() : profile.describe();
    }

    boolean excessBank(Agent owner, Observation observation, LiveTurtlePolicy.Allocation allocation) {
        if (!allocation.live()) return false;
        List<String> active = banks(owner, observation.step).stream().map(Bank::owner).sorted().toList();
        return active.indexOf(owner.getName()) >= allocation.groupCap();
    }

    void publish(Agent owner, Bank bank) {
        owner.mapLocation(bank.target()).ifPresent(l -> reports.put(owner.getName(), new Report(l, bank)));
    }
    void remove(Agent owner) {
        reports.remove(owner.getName()); customers.remove(owner.getName()); collectionIntents.remove(owner.getName());
        releaseTaskSources(owner); cancelDistress(owner);
    }
    List<Bank> banks(Agent receiver, int step) {
        List<Bank> result = new ArrayList<>();
        for (Report report : reports.values()) {
            Bank b = report.bank();
            if (!maps.sameTeam(receiver.getName(), b.owner()) || step - b.step() > 1 || step < b.step()) continue;
            receiver.localLocation(report.location(), 1).ifPresent(target -> {
                Point delta = target.subtract(b.target());
                result.add(new Bank(b.owner(), target, b.position().add(delta), b.type(), b.shell(),
                        b.donation() == null ? null : b.donation().add(delta), b.customer(), b.ready(),
                        b.waitTurns(), b.dynamic(), b.step()));
            });
        }
        return result;
    }
    boolean claim(Agent owner, LocalMap map, Point target, String type, int step, boolean dynamic) {
        if (dynamic && policy.prioritizeScoring() && neededByFriendly(owner, map, target)) return false;
        LiveTurtlePolicy.Allocation allocation = null;
        if (dynamic && livePolicy.enabled) {
            LiveMatchProfile profile = profiles.get(owner.getName());
            if (profile == null || profile.observation() == null || profile.observation().step != step) return false;
            allocation = allocation(owner, profile.observation(), map);
            if (!allocation.allowPromotion() || !liveTargetSafe(owner, profile.observation(), map, target)) return false;
        }
        List<Bank> active = banks(owner, step);
        if (active.stream().anyMatch(b -> !b.owner().equals(owner.getName()) && map.sameTile(b.target(), target))) return false;
        // Admission enforces a faction-wide capacity without exposing any unaligned
        // peer's identity, location, capabilities, or assignment to the requester.
        long admitted = reports.values().stream().filter(r -> r.location().simulation().equals(owner.mapSimulation())
                && step - r.bank().step() <= 1 && step >= r.bank().step() && !r.bank().owner().equals(owner.getName())).count();
        if (admitted >= (allocation == null ? activeCap() : allocation.teamCap())
                || allocation != null && active.stream().filter(b -> !b.owner().equals(owner.getName())).count() >= allocation.groupCap()) return false;
        publish(owner, new Bank(owner.getName(), target, target, type, Set.of(), null, "", false, 12, dynamic, step));
        return true;
    }
    void observe(Agent owner, Observation observation, LocalMap map, Point position) {
        if (livePolicy.enabled) profile(owner, observation, map);
        enemyUses.removeIf(u -> u.location().simulation().equals(owner.mapSimulation())
                && observation.step - u.location().step() > policy.trafficAge());
        for (Observation.Thing d : observation.things) {
            if (!d.type().equals("dispenser")) continue;
            int enemies = 0, friends = 0;
            Point target = position.add(d.position());
            for (Observation.Thing entity : observation.things) {
                if (!entity.type().equals("entity") || map.distance(entity.position(), d.position()) > 4) continue;
                if (entity.details().equals(observation.team)) friends++; else enemies++;
            }
            final int e = enemies, f = friends;
            owner.mapLocation(target).ifPresent(l -> traffic.put(owner.getName() + "/" + map.topology().key(target), new Traffic(l, e, f)));
            boolean attempted = observation.things.stream().anyMatch(t -> t.type().equals("entity")
                    && !t.details().equals(observation.team) && map.distance(t.position(), d.position()) <= 2);
            if (attempted) owner.mapLocation(target).ifPresent(l -> {
                if (enemyUses.stream().noneMatch(u -> u.location().equals(l))) enemyUses.addLast(new EnemyUse(l));
            });
        }
    }
    double value(Agent owner, Observation observation, LocalMap map, Point target) {
        int enemy = 0, friendly = 0;
        for (Traffic t : traffic.values()) {
            if (!maps.sameTeam(owner.getName(), t.location().frame()) || observation.step - t.location().step() > 10) continue;
            Optional<Point> p = owner.localLocation(t.location(), 10);
            if (p.isPresent() && map.sameTile(p.get(), target)) { enemy = Math.max(enemy, t.enemy()); friendly = Math.max(friendly, t.friendly()); }
        }
        String type = map.dispenserType(target);
        int alternative = map.dispensers(type).stream().filter(p -> !map.sameTile(p, target))
                .mapToInt(p -> map.distance(p, target)).min().orElse(20);
        boolean demanded = observation.tasks.stream().flatMap(t -> t.requirements().stream()).anyMatch(r -> r.blockType().equals(type));
        List<Bank> active = banks(owner, observation.step);
        int coverage = upperBound > 0 && upperBound <= 3 && demanded && active.stream().anyMatch(b -> b.type().equals(type))
                && map.dispensers(type).size() <= band().cap() ? 3 : 0;
        return enemy * 12 + friendly * 2 + (enemy > 0 ? Math.min(20, alternative) : 0) + (demanded ? 2 : 0) + coverage;
    }
    boolean hasEnemyEvidence(Agent owner, Observation observation, LocalMap map, Point target) {
        return traffic.values().stream().anyMatch(t -> t.enemy() > 0 && maps.sameTeam(owner.getName(), t.location().frame())
                && owner.localLocation(t.location(), 10).filter(p -> map.sameTile(p, target)).isPresent());
    }
    int enemyUseSteps(Agent owner, LocalMap map, Point target) {
        return (int) enemyUses.stream().filter(u -> owner.localLocation(u.location(), policy.trafficAge())
                        .filter(p -> map.sameTile(p, target)).isPresent())
                .map(u -> u.location().step()).distinct().count();
    }
    boolean worthwhile(Agent owner, Observation o, LocalMap map, Point target, LiveTurtlePolicy.Allocation allocation) {
        if (allocation.live() && !liveTargetSafe(owner, o, map, target)) return false;
        if (enemyUseSteps(owner, map, target) < allocation.policy().enemyObservations()) return false;
        String type = map.dispenserType(target);
        return map.dispensers(type).stream().filter(p -> !map.sameTile(p, target))
                .mapToInt(p -> map.distance(p, target)).min().orElse(20) >= allocation.policy().minimumAlternativeDistance();
    }

    private boolean liveTargetSafe(Agent owner, Observation o, LocalMap map, Point target) {
        String type = map.dispenserType(target);
        if (type == null || o.tasks.stream().flatMap(t -> t.requirements().stream()).noneMatch(r -> r.blockType().equals(type))) return false;
        if (neededByFriendly(owner, map, target) || map.markedFootprint(target,
                Set.of(Direction.N.offset, Direction.E.offset, Direction.S.offset, Direction.W.offset))) return false;
        // A discovery count is only a lower bound. Preserve at least one known usable source.
        Set<Point> usable = map.collectionSources(type);
        return map.dispensers(type).stream().anyMatch(p -> !map.sameTile(p, target)
                && usable.stream().anyMatch(u -> map.sameTile(u, p)));
    }
    boolean reserveCustomer(Agent owner, String bank, LocalMap map, Point source) {
        for (var entry : customers.entrySet()) {
            Customer c = entry.getValue();
            if (!entry.getKey().equals(owner.getName()) && c.bank().equals(bank)
                    && maps.sameTeam(owner.getName(), entry.getKey())
                    && owner.localLocation(c.location(), 3).filter(p -> map.sameTile(p, source)).isPresent()) return false;
        }
        Optional<MapSyncManager.Location> location = owner.mapLocation(source);
        if (location.isEmpty()) return false;
        customers.put(owner.getName(), new Customer(location.get(), bank));
        return true;
    }
    void releaseCustomer(Agent owner) { customers.remove(owner.getName()); }
    void collecting(Agent owner, Point source) {
        owner.mapLocation(source).ifPresent(l -> collectionIntents.put(owner.getName(), l));
    }
    void reserveTaskSources(Agent owner, Collection<Point> sources) {
        List<MapSyncManager.Location> locations = sources.stream().distinct().map(owner::mapLocation)
                .flatMap(Optional::stream).toList();
        taskSources.put(owner.getName(), locations);
    }
    void releaseTaskSources(Agent owner) { taskSources.remove(owner.getName()); }
    boolean neededByFriendly(Agent owner, LocalMap map, Point target) {
        for (var entry : taskSources.entrySet()) {
            if (entry.getKey().equals(owner.getName()) || !maps.sameTeam(owner.getName(), entry.getKey())) continue;
            if (entry.getValue().stream().anyMatch(location -> owner.localLocation(location, 1)
                    .filter(p -> map.sameTile(p, target)).isPresent())) return true;
        }
        for (MapSyncManager.Peer peer : owner.mapPeers(0)) {
            if (peer.deactivated() || peer.blocks() != 0) continue;
            MapSyncManager.Location intent = collectionIntents.get(peer.name());
            if (owner.localLocation(intent, 1).filter(p -> map.sameTile(p, target)).isPresent()) return true;
        }
        return false;
    }

    void distress(Agent owner, Observation o, LocalMap map, Point position, Point target, Point enemy, boolean attacked) {
        int window = adjacentDamage > recharge ? Math.min(7, Math.max(1, (o.energy - 1) / (adjacentDamage - recharge))) : 7;
        long attackers = o.things.stream().filter(t -> t.type().equals("entity") && !t.details().equals(o.team)
                && t.position().distance(Point.ZERO) <= 5).count();
        if (adjacentDamage > recharge) window = Math.min(window, Math.max(1,
                (o.energy - 1) / Math.max(1, adjacentDamage * Math.max(1, (int) attackers) - recharge)));
        else window = Math.max(1, window / Math.max(1, (int) attackers));
        final int survival = window;
        owner.mapLocation(position).ifPresent(l -> calls.put(owner.getName(), new Distress(l,
                enemy == null ? null : position.add(enemy), o.energy, survival, attacked)));
    }
    void cancelDistress(Agent owner) { calls.remove(owner.getName()); helpers.remove(owner.getName()); }
    boolean hasDistress(Agent owner) { return calls.containsKey(owner.getName()); }

    /** Route/adoption/first-hit estimate, actual one-cell movement, and an action-order margin. */
    Action assist(Agent owner, Observation o, LocalMap map, Point position, long deadline) {
        for (var entry : calls.entrySet()) {
            Distress call = entry.getValue();
            if (!maps.sameTeam(owner.getName(), entry.getKey()) || entry.getKey().equals(owner.getName())) continue;
            Optional<Point> center = owner.localLocation(call.turtle(), 1);
            if (center.isEmpty() || call.attacker() == null) continue;
            String helper = helpers.get(entry.getKey());
            if (helper != null && !helper.equals(owner.getName()) && owner.mapPeers(1).stream().anyMatch(p -> p.name().equals(helper) && !p.deactivated())) continue;
            Point enemy = call.attacker().add(center.get().subtract(call.turtle().point()));
            if (map.distance(position, enemy) > call.window()) continue;
            boolean visible = map.distance(position, enemy) <= o.vision();
            Point relative = map.relative(position, enemy);
            if (visible && o.things.stream().noneMatch(t -> t.position().equals(relative) && t.type().equals("entity") && !t.details().equals(o.team))) continue;
            if (o.canDamage(relative)) {
                helpers.put(entry.getKey(), owner.getName());
                return new Action("clear", new Numeral(relative.x()), new Numeral(relative.y()));
            }
            Observation.RoleInfo digger = o.roles.get("digger");
            if (digger == null || digger.clearRange() <= 1 || digger.speed(0) == 0) continue;
            Set<Point> attackPositions = new HashSet<>();
            for (int x = -digger.clearRange(); x <= digger.clearRange(); x++)
                for (int y = -digger.clearRange() + Math.abs(x); y <= digger.clearRange() - Math.abs(x); y++) {
                    Point p = enemy.add(new Point(x, y));
                    if (!map.sameTile(p, enemy) && map.fits(p, null, false)) attackPositions.add(p);
                }
            Route best = null; int turns = Integer.MAX_VALUE;
            if (o.role.equals("digger")) {
                best = map.route(position, null, attackPositions, null, false, deadline);
                if (best != null) turns = best.distance() + 2;
            } else {
                for (Point zone : map.roles()) {
                    Route toRole = map.route(position, null, Set.of(zone), null, false, deadline);
                    Route toAttack = toRole == null ? null : map.route(zone, null, attackPositions, null, false, deadline);
                    if (toAttack != null && toRole.distance() + toAttack.distance() + 3 < turns) {
                        turns = toRole.distance() + toAttack.distance() + 3;
                        best = toRole.firstAction() == null ? new Route(new Action("adopt", new Identifier("digger")), 0) : toRole;
                    }
                }
            }
            if (best != null && turns <= call.window() && best.firstAction() != null) {
                helpers.put(entry.getKey(), owner.getName()); return best.firstAction();
            }
        }
        return null;
    }
}
