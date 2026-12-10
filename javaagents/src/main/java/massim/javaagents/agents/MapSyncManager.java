package massim.javaagents.agents;

import massim.javaagents.agents.LocalMap.Point;
import java.util.*;

/**
 * In-process discovery and map exchange owned by one MailService. Discovery is
 * separate from behavior messaging: private views are used only to establish a
 * unique encounter, never to assign work to an unaligned agent.
 */
public final class MapSyncManager {
    public record Location(String simulation, String frame, Point point, int step) {}
    record Dimensions(int xPeriod, int yPeriod, boolean widthExact, boolean heightExact) {}
    record Peer(String name, String entity, Point position, String role, Set<String> actions,
                int step, int energy, int movementSpeed, int blocks, boolean deactivated) {}

    private static final class Faction {
        final List<Member> members = new ArrayList<>();
        String simulation = UUID.randomUUID().toString();
        long epoch;
        boolean live = true;
        boolean varyingRoster;
        Set<Member> establishedRoster = Set.of();
        int rejectedStep = -1;
        final Map<Pair, AxisProbe> probes = new HashMap<>();
    }

    private static final class Group {
        final Set<Member> members = new LinkedHashSet<>();
        boolean bootstrap = true;
        MapTopology topology = MapTopology.UNKNOWN;
        int exactWidth, exactHeight;
    }

    private static final class Member {
        final Agent agent;
        final Faction faction;
        long epoch = -1;
        Group group;
        Point offset = Point.ZERO;
        Point position = Point.ZERO;
        LocalMap map;
        View view;
        List<LocalMap.Tile> tiles = List.of();
        int blocks;
        Member(Agent agent, Faction faction) { this.agent = agent; this.faction = faction; singleton(this); }
    }

    private static final class View {
        final Observation observation;
        final Map<Point, Set<String>> cells = new HashMap<>();
        final Set<Point> friendlies = new HashSet<>();
        final Map<MapTopology, Projection> projections = new HashMap<>();
        View(Observation observation) {
            this.observation = observation;
            add(Point.ZERO, "entity:" + observation.team);
            for (Observation.Thing thing : observation.things) {
                add(thing.position(), thing.type() + ":" + thing.details());
                if (thing.type().equals("entity") && thing.details().equals(observation.team)
                        && !thing.position().equals(Point.ZERO)) friendlies.add(thing.position());
            }
            observation.roleZones.forEach(p -> add(p, "roleZone"));
            observation.goalZones.forEach(p -> add(p, "goalZone"));
        }
        private void add(Point point, String fact) { cells.computeIfAbsent(point, ignored -> new HashSet<>()).add(fact); }
        Set<String> at(Point point) { return cells.getOrDefault(point, Set.of()); }
    }

    private static final class Projection {
        final Map<Point, Set<String>> facts = new HashMap<>();
        final Set<Point> visible = new HashSet<>();
        boolean valid = true;
        Projection(View view, MapTopology topology) {
            Map<Point, Point> origins = new HashMap<>();
            for (var entry : view.cells.entrySet()) {
                Point key = topology.key(entry.getKey());
                Point previous = origins.putIfAbsent(key, entry.getKey());
                if (previous != null && !previous.equals(entry.getKey())) { valid = false; return; }
                facts.put(key, entry.getValue());
            }
            int vision = view.observation.vision();
            for (int x = -vision; x <= vision; x++) {
                for (int y = -vision + Math.abs(x); y <= vision - Math.abs(x); y++) visible.add(topology.key(new Point(x, y)));
            }
        }
    }

    private record Encounter(Member observer, Member peer, Point relative) {}
    private record Pair(Member observer, Member peer) {}
    private static final class AxisProbe {
        final boolean horizontal;
        final int direction;
        int step;
        Point expected;
        AxisProbe(boolean horizontal, int step, Point expected) {
            this.horizontal = horizontal; this.step = step; this.expected = expected;
            direction = Integer.signum(axis(expected));
        }
        int axis(Point point) { return horizontal ? point.x() : point.y(); }
        int other(Point point) { return horizontal ? point.y() : point.x(); }
    }
    private final Map<String, Member> members = new LinkedHashMap<>();
    private final Map<String, Faction> factions = new HashMap<>();
    private int batchDepth;
    private final Set<Group> pendingShares = new HashSet<>();

    public void beginBatch() { batchDepth++; }
    public void endBatch() {
        if (batchDepth <= 0) throw new IllegalStateException("No map preparation batch");
        if (--batchDepth != 0) return;
        Set<Group> current = new HashSet<>();
        // Encounters can merge or quarantine groups while a batch is being prepared.
        pendingShares.forEach(g -> g.members.forEach(m -> current.add(m.group)));
        pendingShares.clear();
        current.forEach(this::shareNow);
    }

    /** Automatic connection capacity can exceed a simulation's server-announced active roster. */
    public void allowVaryingRoster(String factionName) {
        factions.computeIfAbsent(factionName, ignored -> new Faction()).varyingRoster = true;
    }

    public void register(Agent agent, String factionName) {
        if (members.containsKey(agent.getName())) throw new IllegalArgumentException("Duplicate agent " + agent.getName());
        Faction faction = factions.computeIfAbsent(factionName, ignored -> new Faction());
        Member member = new Member(agent, faction);
        members.put(agent.getName(), member);
        faction.members.add(member);
    }

    /** Called once when an agent begins a simulation, including a step-counter rollback. */
    public void begin(Agent agent) {
        Member member = owned(agent);
        if (member == null) return; // Standalone strategy checks need no registered peers.
        Faction faction = member.faction;
        if (!faction.live || member.epoch == faction.epoch) {
            faction.epoch++;
            faction.simulation = UUID.randomUUID().toString();
            faction.live = true;
            faction.rejectedStep = -1;
            clearFaction(faction);
        }
        member.epoch = faction.epoch;
    }

    public void end(Agent agent) {
        Member member = owned(agent);
        if (member == null || member.epoch != member.faction.epoch || !member.faction.live) return;
        member.faction.live = false;
        clearFaction(member.faction);
    }

    private static void clearFaction(Faction faction) {
        faction.probes.clear();
        faction.establishedRoster = Set.of();
        for (Member member : faction.members) {
            if (member.map != null) member.map.dropShared();
            member.map = null; member.view = null; member.tiles = List.of();
            singleton(member);
        }
    }

    private static void singleton(Member member) {
        member.group = new Group(); member.group.members.add(member); member.offset = Point.ZERO;
    }

    private Member owned(Agent agent) {
        Member member = members.get(agent.getName());
        return member != null && member.agent == agent ? member : null;
    }

    private static boolean active(Member member) {
        return member != null && member.faction.live && member.epoch == member.faction.epoch;
    }

    public String simulation(String name) {
        Member member = members.get(name);
        return active(member) ? member.faction.simulation : "";
    }

    public Set<String> teamMembers(String name) {
        Member member = members.get(name);
        if (!active(member)) return members.containsKey(name) ? Set.of(name) : Set.of();
        Set<String> result = new LinkedHashSet<>();
        member.group.members.stream().filter(MapSyncManager::active).forEach(m -> result.add(m.agent.getName()));
        return Collections.unmodifiableSet(result);
    }

    public boolean sameTeam(String first, String second) {
        Member a = members.get(first), b = members.get(second);
        return active(a) && active(b) && a.faction == b.faction && a.group == b.group;
    }

    Dimensions dimensions(String name) {
        Member member = members.get(name);
        if (!active(member)) return new Dimensions(0, 0, false, false);
        Group group = member.group;
        return new Dimensions(group.topology.xPeriod(), group.topology.yPeriod(), group.exactWidth != 0, group.exactHeight != 0);
    }

    void publish(Agent agent, Observation observation, LocalMap map, Point position, Set<Point> blocks) {
        Member member = owned(agent);
        if (!active(member) || observation.step < 0 || observation.ended) return;
        if (member.view != null && observation.step < member.view.observation.step) return;
        if (member.view != null) {
            Observation previous = member.view.observation;
            if (!previous.entityName.equals(observation.entityName) || !previous.team.equals(observation.team)
                    || previous.teamSize != observation.teamSize) {
                // An identity/roster change is not a coordinate observation. Require a new simulation.
                end(agent);
                return;
            }
        }
        member.map = map; member.position = position; member.blocks = blocks.size();
        member.view = new View(observation);
        member.tiles = map.observedTiles();
        Faction faction = member.faction;
        List<Member> roster = completeRoster(faction, observation.step);
        if (!roster.isEmpty() && faction.rejectedStep != observation.step) {
            Set<Member> current = Set.copyOf(roster);
            if (!faction.establishedRoster.isEmpty() && !faction.establishedRoster.equals(current)) {
                end(agent); return; // Membership can change only at a new simulation boundary.
            }
            faction.establishedRoster = current;
            discover(faction, observation.step, roster);
            Set<Group> groups = new HashSet<>();
            roster.forEach(m -> groups.add(m.group));
            groups.forEach(this::share);
        } else share(member.group);
    }

    private static List<Member> completeRoster(Faction faction, int step) {
        List<Member> roster = faction.varyingRoster ? faction.members.stream()
                .filter(m -> active(m) && m.view != null && m.view.observation.step == step).toList() : faction.members;
        if (roster.isEmpty()) return List.of();
        Set<String> identities = new HashSet<>();
        String serverTeam = null;
        for (Member member : roster) {
            if (!active(member) || member.view == null) return List.of();
            Observation view = member.view.observation;
            if (view.step != step || view.team.isEmpty() || view.entityName.isEmpty()
                    || view.teamSize != roster.size() || !identities.add(view.entityName)) return List.of();
            if (serverTeam == null) serverTeam = view.team;
            if (!serverTeam.equals(view.team)) return List.of();
        }
        return roster;
    }

    private void discover(Faction faction, int step, List<Member> roster) {
        List<Encounter> encounters = new ArrayList<>();
        Map<Pair, List<Point>> possible = new HashMap<>();
        Set<Member> unmatched = new HashSet<>();
        int lowerX = 1, lowerY = 1, maximumVision = 0;
        for (Member member : roster) {
            maximumVision = Math.max(maximumVision, member.view.observation.vision());
            for (Point point : member.view.cells.keySet()) {
                lowerX = Math.max(lowerX, 2 * Math.abs(point.x()));
                lowerY = Math.max(lowerY, 2 * Math.abs(point.y()));
            }
        }
        for (Member observer : roster) {
            for (Point relative : observer.view.friendlies) {
                Member match = null;
                int count = 0;
                for (Member peer : roster) {
                    if (peer != observer && compatible(observer.view, peer.view, relative, lowerX, lowerY, maximumVision)) {
                        possible.computeIfAbsent(new Pair(observer, peer), ignored -> new ArrayList<>()).add(relative);
                        match = peer;
                        count++;
                    }
                }
                // The full roster is present, so the true peer must be among the candidates.
                // A missing/ambiguous candidate never authorizes a guessed identity.
                if (count == 1) encounters.add(new Encounter(observer, match, relative));
                if (count == 0) unmatched.add(observer);
            }
        }
        for (Encounter encounter : encounters) {
            if (!join(encounter)) {
                faction.rejectedStep = step;
                return;
            }
        }
        if (!learnExactPeriods(faction, step, encounters, possible, unmatched, roster)) faction.rejectedStep = step;
    }

    private static boolean compatible(View observer, View peer, Point relative, int lowerX, int lowerY, int maximumVision) {
        if (compatibleWithoutWrapping(observer, peer, relative)) return true;
        // A small torus can place a visible fact on a different nearest image in
        // each view. Include every possible short period rather than excluding
        // the true peer and accidentally making a wrong candidate look unique.
        List<Integer> widths = new ArrayList<>(List.of(0)), heights = new ArrayList<>(List.of(0));
        for (int size = lowerX; size <= 2 * maximumVision; size++) widths.add(size);
        for (int size = lowerY; size <= 2 * maximumVision; size++) heights.add(size);
        for (int width : widths) {
            for (int height : heights) {
                if (width == 0 && height == 0) continue;
                MapTopology topology = new MapTopology(width, height);
                Projection a = observer.projections.computeIfAbsent(topology, p -> new Projection(observer, p));
                Projection b = peer.projections.computeIfAbsent(topology, p -> new Projection(peer, p));
                if (!a.valid || !b.valid) continue;
                boolean matches = true;
                for (Point point : b.visible) {
                    Point translated = topology.key(point.add(relative));
                    if (a.visible.contains(translated)
                            && !b.facts.getOrDefault(point, Set.of()).equals(a.facts.getOrDefault(translated, Set.of()))) {
                        matches = false;
                        break;
                    }
                }
                if (matches) return true;
            }
        }
        return false;
    }

    private static boolean compatibleWithoutWrapping(View observer, View peer, Point relative) {
        int vision = peer.observation.vision();
        for (int x = -vision; x <= vision; x++) {
            for (int y = -vision + Math.abs(x); y <= vision - Math.abs(x); y++) {
                Point point = new Point(x, y);
                Point inObserver = point.add(relative);
                if (inObserver.distance(Point.ZERO) <= observer.observation.vision()
                        && !peer.at(point).equals(observer.at(inObserver))) return false;
            }
        }
        return true;
    }

    private boolean join(Encounter encounter) {
        Member a = encounter.observer, b = encounter.peer;
        Group target = a.group, incoming = b.group;
        Point desiredOffset = calculatePeerOffset(a.position, encounter.relative, b.position, a.offset);
        if (target == incoming) {
            Point residual = b.offset.subtract(desiredOffset);
            MapTopology next = target.topology.withLoop(residual);
            if (!plausible(next, target.members) || !exactConsistent(target, next)) { quarantine(target); return false; }
            target.topology = next;
            return true;
        }
        MapTopology next = target.topology.combine(incoming.topology);
        Set<Member> joined = new LinkedHashSet<>(target.members); joined.addAll(incoming.members);
        if (!plausible(next, joined) || !exactConsistent(target, next) || !exactConsistent(incoming, next)) {
            quarantine(target); quarantine(incoming); return false;
        }
        Point shift = desiredOffset.subtract(b.offset);
        for (Member member : incoming.members) {
            member.offset = member.offset.add(shift);
            member.group = target;
            target.members.add(member);
        }
        target.topology = next;
        target.bootstrap = true;
        target.exactWidth = Math.max(target.exactWidth, incoming.exactWidth);
        target.exactHeight = Math.max(target.exactHeight, incoming.exactHeight);
        return true;
    }

    private static boolean exactConsistent(Group group, MapTopology topology) {
        return (group.exactWidth == 0 || group.exactWidth == topology.xPeriod())
                && (group.exactHeight == 0 || group.exactHeight == topology.yPeriod());
    }

    /**
     * A loop is minimal only when no earlier wrap could have been missed. Track
     * consecutive complete views while a same-row/column relative separation
     * grows by at most one tile per step. The first possible wrapped sighting
     * must identify that peer uniquely. A gap, turn, or ambiguous candidate
     * cancels the proof; ordinary loop evidence still supplies a safe period.
     */
    private static boolean learnExactPeriods(Faction faction, int step, List<Encounter> encounters,
                                             Map<Pair, List<Point>> possible, Set<Member> unmatched, List<Member> roster) {
        Map<Pair, Point> certain = new HashMap<>();
        encounters.forEach(e -> certain.put(new Pair(e.observer, e.peer), e.relative));
        for (Member a : roster) {
            for (Member b : roster) {
                if (a == b || a.group != b.group) continue;
                Pair pair = new Pair(a, b);
                Point expected = b.position.add(b.offset).subtract(a.position.add(a.offset));
                AxisProbe probe = faction.probes.get(pair);
                if (probe != null && probe.step == step) continue;
                if (unmatched.contains(a)) { faction.probes.remove(pair); continue; }
                if (probe != null) {
                    int growth = Math.abs(probe.axis(expected)) - Math.abs(probe.axis(probe.expected));
                    if (step != probe.step + 1 || probe.other(expected) != 0 || growth < 0 || growth > 1
                            || Integer.signum(probe.axis(expected)) != probe.direction) {
                        faction.probes.remove(pair);
                    } else {
                        List<Point> sightings = possible.getOrDefault(pair, List.of());
                        Point alias = sightings.stream().filter(p -> !p.equals(expected)).findFirst().orElse(null);
                        if (alias == null) {
                            probe.step = step; probe.expected = expected;
                            continue;
                        }
                        faction.probes.remove(pair);
                        if (sightings.size() == 1 && alias.equals(certain.get(pair))) {
                            Point residual = expected.subtract(alias);
                            if (probe.other(residual) == 0) {
                                MapTopology next = a.group.topology.withLoop(residual);
                                int measured = Math.abs(probe.axis(residual));
                                if (!plausible(next, a.group.members) || !exactConsistent(a.group, next)
                                        || (probe.horizontal ? next.xPeriod() : next.yPeriod()) != measured) {
                                    quarantine(a.group); return false;
                                }
                                a.group.topology = next;
                                if (probe.horizontal) a.group.exactWidth = measured;
                                else a.group.exactHeight = measured;
                            }
                        }
                        continue;
                    }
                }
                if (expected.equals(certain.get(pair))) {
                    if (expected.y() == 0 && expected.x() != 0 && a.group.exactWidth == 0) {
                        faction.probes.put(pair, new AxisProbe(true, step, expected));
                    } else if (expected.x() == 0 && expected.y() != 0 && a.group.exactHeight == 0) {
                        faction.probes.put(pair, new AxisProbe(false, step, expected));
                    }
                }
            }
        }
        return true;
    }

    private static boolean plausible(MapTopology topology, Collection<Member> group) {
        for (Member member : group) {
            if (member.view == null) continue;
            for (Point point : member.view.cells.keySet()) {
                if (topology.xPeriod() != 0 && 2L * Math.abs(point.x()) > topology.xPeriod()) return false;
                if (topology.yPeriod() != 0 && 2L * Math.abs(point.y()) > topology.yPeriod()) return false;
            }
        }
        return true;
    }

    private static void quarantine(Group group) {
        for (Member member : List.copyOf(group.members)) {
            member.faction.probes.clear();
            if (member.map != null) {
                member.map.dropShared();
                member.tiles = List.copyOf(member.map.snapshot());
            }
            singleton(member);
        }
    }

    private void share(Group group) {
        if (batchDepth > 0) { pendingShares.add(group); return; }
        shareNow(group);
    }

    private void shareNow(Group group) {
        if (group.members.size() < 2) return;
        LocalMap shared = new LocalMap();
        shared.setTopology(group.topology);
        for (Member member : group.members) {
            List<LocalMap.Tile> incoming = group.bootstrap && member.map != null ? member.map.snapshot() : member.tiles;
            shared.merge(incoming, member.offset);
        }
        List<LocalMap.Tile> tiles = shared.snapshot();
        for (Member member : group.members) {
            if (member.map == null) continue;
            member.map.setTopology(group.topology);
            member.map.merge(tiles, Point.ZERO.subtract(member.offset));
        }
        group.bootstrap = false;
    }

    Optional<Location> location(String owner, Point point) {
        Member member = members.get(owner);
        if (!active(member) || member.view == null) return Optional.empty();
        return Optional.of(new Location(member.faction.simulation, owner, point, member.view.observation.step));
    }

    Optional<Point> translate(String receiver, Location location, int maximumAge) {
        if (location == null || location.point == null) return Optional.empty();
        Member target = members.get(receiver), source = members.get(location.frame);
        if (!sameTeam(receiver, location.frame) || target.view == null || source.view == null
                || !target.faction.simulation.equals(location.simulation) || location.step < 0
                || location.step > source.view.observation.step) return Optional.empty();
        int age = target.view.observation.step - location.step;
        if (age < 0 || age > maximumAge) return Optional.empty();
        Point point = toLocal(toShared(location.point, source.offset), target.offset);
        return Optional.of(target.group.topology.near(point, target.position));
    }

    List<Peer> peers(String receiver, int maximumAge) {
        Member target = members.get(receiver);
        if (!active(target) || target.view == null) return List.of();
        List<Peer> result = new ArrayList<>();
        for (Member member : target.group.members) {
            if (member == target || !active(member) || member.view == null) continue;
            Observation view = member.view.observation;
            int age = target.view.observation.step - view.step;
            if (age < 0 || age > maximumAge) continue;
            Observation.RoleInfo role = view.roles.get(view.role);
            Set<String> actions = role == null ? Set.of() : role.actions();
            int speed = role == null || view.deactivated ? 0 : Math.min(1, role.speed(member.blocks));
            Point point = target.group.topology.near(toLocal(toShared(member.position, member.offset), target.offset), target.position);
            result.add(new Peer(member.agent.getName(), view.entityName, point, view.role, actions,
                    view.step, view.energy, speed, member.blocks, view.deactivated));
        }
        return List.copyOf(result);
    }

    /**
     * Calculates the coordinate offset needed to translate
     * another agent's local coordinates into our team's coordinate frame.
     * The caller must verify the peer's identity and obtain all three positions
     * from the same observation step. A faction name alone does not align maps.
     *
     * @param myPosition Our position in our local coordinate system.
     * @param peerRelativePosition The other agent's position
     *        relative to us.
     * @param peerPosition The other agent's position in its
     *        own local coordinate system.
     * @param myOffset Our own local-to-shared coordinate offset.
     */
    public static Point calculatePeerOffset(
            Point myPosition,
            Point peerRelativePosition,
            Point peerPosition,
            Point myOffset) {

        return myOffset
                .add(myPosition)
                .add(peerRelativePosition)
                .subtract(peerPosition);
    }

    /**
     * Converts a local coordinate into the aligned frame identified by offset.
     * This does not make the location meaningful to agents outside that map team.
     */
    public static Point toShared(Point local, Point offset) {
        return local.add(offset);
    }

    /**
     * Converts an aligned-frame coordinate into local coordinates.
     */
    public static Point toLocal(Point shared, Point offset) {
        return shared.subtract(offset);
    }
}
