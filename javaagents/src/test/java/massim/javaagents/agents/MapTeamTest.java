package massim.javaagents.agents;

import eis.iilang.*;
import massim.javaagents.MailService;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Discovery, transitive membership, frame safety, topology, and observation freshness. */
public final class MapTeamTest {
    public static void main(String[] args) throws Exception {
        isolatedAgentsAndUniqueEncounter();
        transitiveTeamMerging();
        ambiguityAndIncompleteRoster();
        varyingRosterRounds();
        batchedMapSharing();
        differentVisionRanges();
        simulationLifecycleAndStaleMessages();
        capabilitiesAndIdentityChanges();
        verifiedWrapLoops();
        exactDimensionsNeedContinuousEvidence();
        smallWrappedViews();
        contradictoryLoopRevalidates();
        mapFreshnessAndFootprints();
        System.out.println("Map discovery, team boundaries, merging, lifecycle, freshness, and wrapping checks passed.");
    }

    private static void batchedMapSharing() throws Exception {
        World world = new World();
        Probe a = world.add("BatchA", "a", Point.ZERO), b = world.add("BatchB", "b", new Point(2, 0));
        world.dispensers.put(new Point(6, 0), "b0");
        world.mail.maps().beginBatch();
        try { world.turn(0); } finally { world.mail.maps().endBatch(); }
        check(a.mapTeamMembers().size() == 2 && a.map.dispensers("b0").contains(new Point(6, 0)),
                "Batched preparation must finish discovery and translated map sharing before actions");
        b.position = new Point(1, 0); world.dispensers.put(new Point(7, 0), "b1");
        world.mail.maps().beginBatch();
        try { b.publish(world.view(b, 1)); } finally { world.mail.maps().endBatch(); }
        check(a.map.dispensers("b1").contains(new Point(7, 0)), "Existing groups still share partial batches when another participant has no update");
    }

    private static void varyingRosterRounds() throws Exception {
        World world = new World();
        world.mail.maps().allowVaryingRoster("configured-Blue");
        for (int i = 0; i < 40; i++) world.add("Roster" + i, "server-" + i,
                new Point(i == 1 ? 2 : i * 20, 0));
        MapSyncManager.Location previous = null;
        for (int count : new int[]{10, 40, 10}) {
            world.agents.forEach(Agent::endMapSimulation);
            world.activeCount = count;
            world.activeAgents().forEach(Agent::beginMapSimulation);
            Probe first = world.agents.get(0);
            for (int i = 0; i < count - 1; i++) world.agents.get(i).publish(world.view(world.agents.get(i), 0));
            check(first.mapTeamMembers().size() == 1, "A missing active participant must defer discovery, including automatic rosters");
            Probe last = world.agents.get(count - 1); last.publish(world.view(last, 0));
            check(first.mapTeamMembers().equals(Set.of("Roster0", "Roster1")), "Complete current roster must align despite unused connection capacity");
            if (previous != null) check(first.localLocation(previous, 100).isEmpty(), "Changing match rosters must invalidate old locations");
            previous = first.mapLocation(Point.ZERO).orElseThrow();
            if (count < 40) check(!world.mail.sameTeam("Roster0", "Roster39"), "An inactive connection is not an available teammate");
        }
    }

    private static void isolatedAgentsAndUniqueEncounter() throws Exception {
        World world = new World();
        Probe a = world.add("MG1", "server-blue-11", new Point(0, 0));
        Probe b = world.add("MG11", "unrelated-server-name", new Point(30, 0));
        Probe outsider = world.add("MG2", "server-red", new Point(70, 0), "Red");
        world.turn(0);
        check(a.mapTeamMembers().equals(Set.of("MG1")), "A faction does not establish a map team");
        world.mail.sendMessage(new Percept("work"), b.getName(), a.getName());
        world.mail.broadcast(new Percept("work"), a.getName());
        check(b.messages.isEmpty() && outsider.messages.isEmpty(), "No work orders may cross map-team boundaries");
        check(a.mapPeers(1).isEmpty(), "Unaligned peers must not expose positions or capabilities");
        MapSyncManager.Location unaligned = b.mapLocation(Point.ZERO).orElseThrow();
        check(a.localLocation(unaligned, 10).isEmpty(), "Private coordinates must not be interpreted without alignment");

        b.position = new Point(-28, 0); // Physical (2,0), local origin remains (30,0).
        world.dispensers.put(new Point(6, 0), "b0");
        world.turn(1);
        check(a.mapTeamMembers().equals(Set.of("MG1", "MG11")), "A uniquely identified encounter must join teams");
        check(b.position.equals(new Point(-28, 0)), "Merging must preserve private pose");
        check(a.map.dispensers("b0").contains(new Point(6, 0)), "An explored remote dispenser must be merged with its transform");
        check(!a.map.fits(new Point(2, 0), null, false), "A peer's own body must block another agent's planner");
        check(b.map.fits(b.position, null, false), "A shared body report must not block its owner");
        MapSyncManager.Location landmark = b.mapLocation(new Point(-24, 0)).orElseThrow();
        check(a.localLocation(landmark, 0).orElseThrow().equals(new Point(6, 0)), "Typed landmarks must translate between private frames");
        world.mail.sendMessage(new Percept("work"), b.getName(), a.getName());
        world.mail.broadcast(new Percept("teamWork"), a.getName());
        check(b.messages.size() == 2 && outsider.messages.isEmpty(), "Unicast and broadcast must stay within the merged team");
        check(a.mapPeers(0).get(0).position().equals(new Point(2, 0)), "Peer positions must be in the receiving frame");
        int before = b.messages.size();
        a.sendMessage(new Percept("forged"), b.getName(), outsider.getName());
        check(b.messages.size() == before, "An agent must not substitute another sender identity");

        a.publish(world.view(a, 3));
        check(a.mapPeers(0).isEmpty(), "Old peer positions must not be treated as current staffing evidence");
        check(a.localLocation(landmark, 0).isEmpty(), "Location freshness must be checked independently of membership");
        a.publish(world.view(a, 2));
        check(a.mapLocation(Point.ZERO).orElseThrow().step() == 3, "Delayed discovery snapshots must be ignored");
    }

    private static void transitiveTeamMerging() throws Exception {
        World world = new World();
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        Probe c = world.add("C", "c", new Point(20, 0));
        Probe d = world.add("D", "d", new Point(20, 3));
        world.dispensers.put(new Point(22, 4), "b1");
        world.turn(0);
        check(a.mapTeamMembers().equals(Set.of("A", "B")), "The horizontal pair must form its own team");
        check(c.mapTeamMembers().equals(Set.of("C", "D")), "The vertical pair must form its own team");
        MapSyncManager.Location oldFrame = d.mapLocation(new Point(1, 0)).orElseThrow();
        d.position = new Point(0, 10); // The old landmark is now outside every current view.
        b.position = new Point(17, 0); // Bridge B at world (19,0), beside C and D.
        world.turn(1);
        for (Probe probe : world.agents) {
            check(probe.mapTeamMembers().equals(Set.of("A", "B", "C", "D")), "Join every member of both components, including unseen agents");
        }
        check(a.localLocation(oldFrame, 2).orElseThrow().equals(new Point(21, 3)), "A private frame ID must stay valid after a transitive team merge");
        check(a.map.dispensers("b1").contains(new Point(22, 4)), "Joining must bootstrap old terrain that neither component currently sees");
        check(a.map.observedTiles().size() < a.map.snapshot().size() && a.map.observedTiles().stream().allMatch(t -> t.step() == 1),
                "Established-team payloads must contain current direct observations rather than echoing imported history");
    }

    private static void ambiguityAndIncompleteRoster() throws Exception {
        World world = new World();
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        Probe c = world.add("C", "c", new Point(20, 0));
        Probe d = world.add("D", "d", new Point(22, 0));
        a.publish(world.view(a, 0)); b.publish(world.view(b, 0));
        check(a.mapTeamMembers().size() == 1, "A partial roster must not make an ambiguous identity look unique");
        c.publish(world.view(c, 0)); d.publish(world.view(d, 0));
        for (Probe probe : world.agents) check(probe.mapTeamMembers().size() == 1, "Symmetric anonymous pairs must remain unaligned");
        d.position = new Point(-2, 3);
        world.turn(1);
        check(a.mapTeamMembers().equals(Set.of("A", "B")), "Discovery must retry after ambiguity resolves");
        // A duplicate server identity makes the roster untrustworthy even though client names differ.
        World duplicate = new World();
        Probe first = duplicate.add("X", "same", Point.ZERO);
        duplicate.add("Y", "same", new Point(2, 0));
        duplicate.turn(0);
        check(first.mapTeamMembers().size() == 1, "Duplicate server identities must not establish alignment");
    }

    private static void differentVisionRanges() throws Exception {
        World world = new World();
        Probe a = world.add("A", "long-range", Point.ZERO);
        Probe b = world.add("B", "short-range", new Point(4, 0));
        a.vision = 5; b.vision = 1;
        world.turn(0);
        check(a.mapTeamMembers().size() == 2, "A unique overlapping view can verify a one-way sighting");
    }

    private static void simulationLifecycleAndStaleMessages() throws Exception {
        World world = new World();
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        world.turn(4);
        MapSyncManager.Location old = a.mapLocation(new Point(1, 0)).orElseThrow();
        a.endMapSimulation();
        check(!world.mail.sameTeam("A", "B"), "One simEnd must immediately invalidate the old team's routing");
        a.beginMapSimulation();
        a.publish(world.view(a, 0));
        check(a.mapTeamMembers().size() == 1, "A new round must not reuse the other agent's old snapshot");
        b.endMapSimulation(); // A late old-round simEnd must not invalidate A's new round.
        b.beginMapSimulation();
        world.turn(0);
        check(a.mapTeamMembers().size() == 2, "Fresh observations must establish a new simulation's team");
        check(a.localLocation(old, 100).isEmpty(), "Locations from the previous simulation must be rejected");
        check(!old.simulation().equals(a.mapSimulation()), "Frame lifetime must be scoped to the simulation");
    }

    private static void verifiedWrapLoops() throws Exception {
        World world = new World();
        world.topology = new MapTopology(10, 12);
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        world.turn(0);
        a.position = new Point(9, 0);
        world.turn(1);
        check(a.map.topology().xPeriod() == 10 && a.map.topology().yPeriod() == 0, "A verified repeat encounter must infer the horizontal loop period");
        check(!a.mapDimensions().widthExact(), "A gap between encounters establishes a period, not necessarily the minimal width");
        Route route = a.map.route(a.position, null, Set.of(Point.ZERO), null, false, deadline());
        check(route != null && route.distance() == 1 && route.firstAction().toProlog().equals("move(e)"), "A* must route across a verified seam");
        check(a.map.sameTile(new Point(10, 0), Point.ZERO), "Map lookup must recognize proven aliases without rebasing the pose");
        a.position = new Point(9, 11);
        world.turn(2);
        check(a.map.topology().equals(new MapTopology(10, 12)), "Independent verified loops must infer both axes");
        check(a.localLocation(b.mapLocation(Point.ZERO).orElseThrow(), 0).orElseThrow().equals(new Point(12, 12)), "Shared locations must choose a nearby periodic image");
        check(a.position.equals(new Point(9, 11)), "Topology inference must preserve the unwrapped private pose");
    }

    private static void capabilitiesAndIdentityChanges() throws Exception {
        World world = new World();
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        world.turn(0);
        Observation loaded = world.view(b, 1);
        Set<Point> blocks = Set.of(new Point(1, 0), new Point(0, 1));
        b.map.observeFootprint(loaded, b.position, blocks);
        b.shareMap(loaded, b.map, b.position, blocks);
        a.publish(world.view(a, 1));
        MapSyncManager.Peer peer = a.mapPeers(0).get(0);
        check(peer.blocks() == 2 && peer.movementSpeed() == 0 && peer.actions().contains("attach"),
                "Peer capability reports must use the current role/load, including configured zero speed");
        Observation changed = world.view(b, 2);
        changed.entityName = "unexpected-reassigned-entity";
        b.publish(changed);
        check(!world.mail.sameTeam("A", "B"), "An identity change must invalidate routing instead of reusing its old transform");
    }

    private static void exactDimensionsNeedContinuousEvidence() throws Exception {
        for (boolean horizontal : new boolean[]{true, false}) {
            World world = new World();
            world.topology = new MapTopology(10, 12);
            Probe a = world.add("A", "a", Point.ZERO);
            world.add("B", "b", horizontal ? new Point(2, 0) : new Point(0, 2));
            world.turn(0);
            for (int step = 1; step <= (horizontal ? 4 : 6); step++) {
                a.position = horizontal ? new Point(-step, 0) : new Point(0, -step);
                world.turn(step);
            }
            MapSyncManager.Dimensions dimensions = a.mapDimensions();
            check(horizontal ? dimensions.widthExact() && dimensions.xPeriod() == 10
                    : dimensions.heightExact() && dimensions.yPeriod() == 12,
                    "A continuous straight relative traversal and its first unique wrapped encounter must prove the exact dimension");
        }
    }

    private static void smallWrappedViews() throws Exception {
        World world = new World();
        world.topology = new MapTopology(6, 8);
        Probe a = world.add("A", "a", Point.ZERO);
        world.add("B", "b", new Point(2, 0));
        world.dispensers.put(new Point(5, 0), "b0");
        world.turn(0);
        check(a.mapTeamMembers().size() == 2, "Discovery must compare periodic projections when different nearest images are visible");
    }

    private static void contradictoryLoopRevalidates() throws Exception {
        World world = new World();
        Probe a = world.add("A", "a", Point.ZERO);
        Probe b = world.add("B", "b", new Point(2, 0));
        world.dispensers.put(new Point(6, 0), "b0");
        world.turn(0);
        Observation aView = world.view(a, 1), bView = world.view(b, 1);
        a.position = new Point(1, 0); // Inject a broken pose estimate, while the physical view remains unchanged.
        a.publish(aView); b.publish(bView);
        check(a.mapTeamMembers().size() == 1 && b.mapTeamMembers().size() == 1, "An impossible loop must quarantine the alignment");
        check(!a.map.dispensers("b0").contains(new Point(6, 0)), "Revalidation must discard imported evidence, retaining only direct observations");
    }

    private static void mapFreshnessAndFootprints() {
        LocalMap map = new LocalMap();
        map.observe(observation(5, 4, List.of(thing(1, 0, "obstacle", ""), thing(2, 0, "marker", "ci"),
                thing(3, 0, "entity", "Other")), new Point(4, 0)), Point.ZERO, null);
        List<Tile> old = map.snapshot();
        map.observe(observation(6, 4, List.of(), null), Point.ZERO, null);
        map.merge(old, Point.ZERO);
        check(!map.obstacle(new Point(1, 0)), "An old shared obstacle must not resurrect after a newer clear observation");
        check(map.fits(new Point(3, 0), null, false), "An old moving occupant must not be imported over a newer empty observation");
        map.observe(observation(7, 4, List.of(thing(3, 0, "entity", "Other"), thing(2, 0, "marker", "ci")), new Point(4, 0)), Point.ZERO, null);
        map.observe(observation(13, 1, List.of(), null), new Point(30, 0), null);
        check(map.fits(new Point(3, 0), null, false) && !map.marked(new Point(2, 0), null), "Unseen occupancy and markers must expire");
        check(!map.goals().isEmpty(), "An unseen goal must remain an uncertain destination during a collection trip");
        map.observe(observation(14, 4, List.of(), null), Point.ZERO, null);
        map.merge(old, Point.ZERO);
        check(map.goals().isEmpty(), "A fresh empty observation must remove a moved goal, even after old map sharing");
        LocalMap donor = new LocalMap();
        donor.observeFootprint(observation(0, 4, List.of(thing(1, 0, "block", "b0")), null), Point.ZERO, Set.of(new Point(1, 0)));
        LocalMap receiver = new LocalMap();
        receiver.observe(observation(0, 1, List.of(), null), new Point(-4, 0), null);
        receiver.merge(donor.snapshot(), Point.ZERO);
        check(!receiver.fits(Point.ZERO, null, false) && !receiver.fits(new Point(1, 0), null, false), "A sender's own body and armor must be occupied in a peer's map");
        check(donor.fitsFootprint(Point.ZERO, Set.of(new Point(1, 0)), false), "The donor must retain ownership-aware movement");
        donor.setTopology(new MapTopology(2, 0));
        check(!donor.fitsFootprint(Point.ZERO, Set.of(new Point(1, 0), new Point(-1, 0)), false), "Wrapping must not let two blocks share the same physical tile");
    }

    static final class Probe extends Agent {
        final String entity, faction;
        final Point origin;
        final LocalMap map = new LocalMap();
        final List<Percept> messages = new ArrayList<>();
        Point position = Point.ZERO;
        int vision = 4;
        Probe(String name, String entity, String faction, Point origin, MailService mail) {
            super(name, mail); this.entity = entity; this.faction = faction; this.origin = origin;
        }
        void publish(Observation view) {
            if (view.step < mapLocation(Point.ZERO).map(MapSyncManager.Location::step).orElse(-1)) {
                shareMap(view, map, position, Set.of()); return;
            }
            map.observe(view, position, null); shareMap(view, map, position, Set.of());
        }
        @Override public void handlePercept(Percept percept) {}
        @Override public Action step() { return null; }
        @Override public void handleMessage(Percept message, String sender) { if (isTeammate(sender)) messages.add(message); }
    }

    static final class World {
        final MailService mail = new MailService();
        final List<Probe> agents = new ArrayList<>();
        final Map<Point, String> dispensers = new HashMap<>();
        MapTopology topology = MapTopology.UNKNOWN;
        int activeCount = Integer.MAX_VALUE;
        List<Probe> activeAgents() { return agents.subList(0, Math.min(activeCount, agents.size())); }
        Probe add(String name, String entity, Point origin) throws Exception { return add(name, entity, origin, "Blue"); }
        Probe add(String name, String entity, Point origin, String faction) throws Exception {
            Probe probe = new Probe(name, entity, faction, origin, mail);
            register(mail, probe, "configured-" + faction);
            agents.add(probe); probe.beginMapSimulation();
            return probe;
        }
        void turn(int step) { for (Probe probe : activeAgents()) probe.publish(view(probe, step)); }
        Observation view(Probe probe, int step) {
            List<Percept> percepts = new ArrayList<>();
            percepts.add(new Percept("name", new Identifier(probe.entity)));
            percepts.add(new Percept("team", new Identifier(probe.faction)));
            percepts.add(new Percept("teamSize", new Numeral(activeAgents().stream().filter(p -> p.faction.equals(probe.faction)).count())));
            percepts.add(new Percept("step", new Numeral(step)));
            percepts.add(role(probe.vision)); percepts.add(new Percept("role", new Identifier("worker")));
            Point physical = probe.origin.add(probe.position);
            for (Probe other : activeAgents()) {
                Point relative = topology.relative(physical, other.origin.add(other.position));
                if (relative.distance(Point.ZERO) <= probe.vision) percepts.add(thing(relative.x(), relative.y(), "entity", other.faction));
            }
            dispensers.forEach((p, t) -> {
                Point relative = topology.relative(physical, p);
                if (relative.distance(Point.ZERO) <= probe.vision) percepts.add(thing(relative.x(), relative.y(), "dispenser", t));
            });
            return new Observation(percepts);
        }
    }

    static void register(MailService mail, Agent agent, String faction) throws Exception {
        var method = MailService.class.getDeclaredMethod("registerAgent", Agent.class, String.class);
        method.setAccessible(true); method.invoke(mail, agent, faction);
    }
    static Percept role(int vision) {
        return new Percept("role", new Identifier("worker"), new Numeral(vision),
                new ParameterList(new Identifier("move"), new Identifier("attach")),
                new ParameterList(new Numeral(2), new Numeral(1), new Numeral(0)), new Numeral(0.3), new Numeral(1));
    }
    static Percept thing(int x, int y, String type, String details) {
        return new Percept("thing", new Numeral(x), new Numeral(y), new Identifier(type), new Identifier(details));
    }
    static Observation observation(int step, int vision, List<Percept> things, Point goal) {
        List<Percept> percepts = new ArrayList<>(things);
        percepts.add(new Percept("step", new Numeral(step))); percepts.add(role(vision));
        percepts.add(new Percept("role", new Identifier("worker")));
        if (goal != null) percepts.add(new Percept("goalZone", new Numeral(goal.x()), new Numeral(goal.y())));
        return new Observation(percepts);
    }
    static long deadline() { return System.nanoTime() + 1_000_000_000L; }
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
