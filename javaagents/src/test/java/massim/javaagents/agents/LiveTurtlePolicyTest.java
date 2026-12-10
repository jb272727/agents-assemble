package massim.javaagents.agents;

import eis.iilang.*;
import java.util.*;
import org.json.JSONObject;
import static massim.javaagents.agents.LocalMap.*;
import static massim.javaagents.agents.MapTeamTest.check;

/** Match facts, constrained staffing, actual deadlines, source safety and round-local evidence. */
public final class LiveTurtlePolicyTest {
    private static final TurtlePolicy BASE = TurtlePolicy.fromJSON(new JSONObject()
            .put("max-active", 1).put("enemy-observations", 3).put("entry-distance", 3)
            .put("max-setup-turns", 13).put("idle-turns", 4).put("reentry-cooldown", 40)
            .put("min-alternative-distance", 8));
    private static final LiveTurtlePolicy LIVE = new LiveTurtlePolicy(new JSONObject().put("enabled", true));

    public static void main(String[] args) throws Exception {
        System.setProperty("mukki.searchNodesPerTurn", "12000");
        staffingAndReserves();
        horizonAndHazards();
        honestEvidenceAndReset();
        sourceSafety();
        committedSourceReservations();
        deadlines();
        System.out.println("Live turtle policy checks passed: 10-40 agents, assembly reserves, late matches, hazards, unknown settings, source protection, reset and action deadlines.");
    }

    private static void staffingAndReserves() {
        for (int size : new int[]{10, 20, 30, 40}) {
            Observation o = observation(size, 800, 100, 4, false, false);
            LiveTurtlePolicy.Allocation a = LIVE.allocate(profile(o), o, BASE, size, -1);
            check(a.teamCap() == size / 10 && a.groupCap() == size / 10 && a.allowPromotion(), "One ceiling slot per ten active agents");
        }
        Observation large = observation(40, 800, 100, 4, false, false);
        check(LIVE.allocate(profile(large), large, BASE, 8, -1).groupCap() == 0, "A four-block task retains eight productive agents in a small aligned group");
        check(LIVE.allocate(profile(large), large, BASE, 9, -1).groupCap() == 1, "Only one spare aligned agent may leave that group");
        check(LIVE.allocate(profile(large), large, BASE, 40, 0).groupCap() == 0, "Zero-cap control overrides every live opportunity");
        check(LIVE.allocate(profile(large), large, BASE, 40, 2).teamCap() == 2, "Explicit cap can lower live allocation");
        Observation solo = observation(10, 400, 100, 1, false, false);
        check(LIVE.allocate(profile(solo), solo, BASE, 3, -1).groupCap() == 0, "Keep at least three scorers even for solo tasks");
        check(LIVE.allocate(profile(solo), solo, BASE, 4, -1).groupCap() == 1, "A genuinely spare aligned agent can bank");
        Observation missing = observation(0, -1, 0, 1, false, false);
        check(!LIVE.allocate(profile(missing), missing, BASE, 40, -1).allowPromotion(), "Missing live size/horizon is not permission to guess");
        Observation empty = observation(10, 400, 100, 0, false, false);
        check(!LIVE.allocate(profile(empty), empty, BASE, 10, -1).allowPromotion(), "No task demand means no new post");
    }

    private static void horizonAndHazards() {
        Observation lastWindow = observation(10, 400, 359, 1, false, false);
        var a = LIVE.allocate(profile(lastWindow), lastWindow, BASE, 10, -1);
        check(a.allowPromotion() && a.enoughTime(13) && !a.enoughTime(14), "Formation, useful service and retirement must fit the horizon");
        Observation expiring = observation(10, 800, 100, 1, false, false);
        expiring.tasks.clear(); expiring.tasks.add(new Observation.Task("short-lived", 110, 10,
                List.of(new Observation.Requirement(new Point(-1, 0), "b0"))));
        check(!a.demandLasts(expiring, "b0", 10), "A long match does not justify a post for demand expiring before setup pays back");
        Observation late = observation(10, 400, 360, 1, false, false);
        check(!LIVE.allocate(profile(late), late, BASE, 10, -1).allowPromotion(), "Reject late formation despite a task deadline beyond game end");
        Observation longer = observation(10, 800, 700, 2, false, false);
        check(LIVE.allocate(profile(longer), longer, BASE, 10, -1).allowPromotion(), "Use the actual longer horizon");
        Observation hazard = observation(40, 800, 100, 2, true, false);
        LiveMatchProfile p = profile(hazard);
        var risky = LIVE.allocate(p, hazard, BASE, 40, -1);
        check(risky.teamCap() == 2 && risky.policy().enemyObservations() == 4 && risky.policy().entryDistance() == 2
                && risky.policy().maximumSetupTurns() == 10 && risky.policy().idleTurns() == 2, "Observed hazards tighten setup, staffing and retention");
        Observation quiet = observation(40, 800, 113, 2, false, false); observe(p, quiet);
        check(LIVE.allocate(p, quiet, BASE, 40, -1).teamCap() == 4, "A hazard is recent evidence, not a permanent generator classification");
        Observation disabled = observation(40, 800, 114, 2, false, true); observe(p, disabled);
        Observation recovered = observation(40, 800, 130, 2, false, false); observe(p, recovered);
        check(!LIVE.allocate(p, recovered, BASE, 40, -1).allowPromotion(), "Deactivation triggers a recovery cooldown even after hazard memory clears");
    }

    private static void honestEvidenceAndReset() {
        Observation o = observation(20, 800, 20, 4, false, false);
        o.things.add(new Observation.Thing(new Point(2, 1), "block", "b3"));
        LiveMatchProfile p = profile(o);
        JSONObject facts = p.describe();
        check(facts.getJSONArray("observedBlockTypes").toList().contains("b3"), "Visible loose blocks also establish observed block types");
        check(!facts.getBoolean("dispenserCountExact") && facts.isNull("eventProbability") && facts.isNull("width"),
                "Two discovered sources and quiet turns cannot reveal hidden generator settings or exact dimensions");
        LocalMap map = new LocalMap(); map.observe(o, Point.ZERO, null);
        p.observe(o, map, new MapSyncManager.Dimensions(100, 100, true, false));
        check(p.describe().getInt("width") == 100 && p.describe().isNull("height"), "Only certified axes become exact dimensions");
        LiveMatchProfile next = profile(observation(10, 400, 0, 1, false, false));
        check(next.describe().getInt("largestObservedTask") == 1 && next.describe().getInt("lastVisibleHazard") == -1
                && next.teamSize() == 10, "A new profile must not reuse previous-round evidence");
    }

    private static void sourceSafety() throws Exception {
        MapTeamTest.World world = new MapTeamTest.World();
        var agent = world.add("Observer", "server-observer", Point.ZERO);
        JSONObject settings = new JSONObject().put("enemy-observations", 3).put("min-alternative-distance", 8)
                .put("live-adaptation", new JSONObject().put("enabled", true));
        world.mail.turtles().configurePolicy(settings);
        Observation last = null;
        for (int step = 0; step < 3; step++) {
            last = observation(10, 400, step, 1, false, false);
            agent.publish(last); world.mail.turtles().observe(agent, last, agent.map, Point.ZERO);
        }
        var allowed = new LiveTurtlePolicy.Allocation(BASE, 1, 1, 397, 24, true, true, "source test");
        Point target = new Point(1, 0);
        check(!world.mail.turtles().worthwhile(agent, last, agent.map, target, allowed), "Do not occupy the only known friendly source, even with enemy evidence");
        agent.map.rememberDispenser(new Point(10, 0), "b0");
        check(world.mail.turtles().worthwhile(agent, last, agent.map, target, allowed), "A distant known usable alternative permits a supported target");
        agent.map.banks(List.of(new TurtleTeam.Bank("BusyBank", new Point(10, 0), new Point(10, 0), "b0",
                Set.of(Direction.N.offset, Direction.E.offset, Direction.S.offset), null, "", false, 8, true, 2)));
        check(!world.mail.turtles().worthwhile(agent, last, agent.map, target, allowed), "A busy bank's hidden dispenser is not a usable fallback source");
    }

    private static void deadlines() {
        Observation o = observation(10, 400, 398, 1, false, false);
        check(o.taskDeadline(o.tasks.get(0)) == 399, "Task deadlines beyond game end must be clipped for planning");
        o.actionDeadline = System.currentTimeMillis() + 1000;
        long bound = o.planningDeadline(35_000_000L);
        check(bound - System.nanoTime() <= 1_000_000_000L && bound > System.nanoTime(), "Node mode still respects actual action deadlines");
        o.actionDeadline = System.currentTimeMillis() - 1;
        check(o.planningDeadline(35_000_000L) <= System.nanoTime(), "Expired requests cannot consume a fresh planning allowance");
    }

    private static void committedSourceReservations() throws Exception {
        MapTeamTest.World world = new MapTeamTest.World();
        var bank = world.add("Bank", "bank", Point.ZERO);
        var builder = world.add("Builder", "builder", new Point(2, 0));
        var unrelated = world.add("Unaligned", "unaligned", new Point(100, 0));
        world.dispensers.put(new Point(1, 0), "b0"); world.turn(0);
        builder.position = new Point(20, 0); world.turn(1);
        TurtleTeam team = world.mail.turtles(); Point source = new Point(1, 0);
        team.reserveTaskSources(unrelated, List.of(new Point(-99, 0)));
        check(!team.neededByFriendly(bank, bank.map, source), "An unaligned source claim cannot affect a bank");
        team.reserveTaskSources(builder, List.of(new Point(-1, 0)));
        check(team.neededByFriendly(bank, bank.map, source), "A committed future trip protects its source even while the builder is far away");
        team.releaseTaskSources(builder);
        check(!team.neededByFriendly(bank, bank.map, source), "Finishing a contract immediately releases its source claims");
        team.reserveTaskSources(builder, List.of(new Point(-1, 0))); world.turn(3);
        check(!team.neededByFriendly(bank, bank.map, source), "Unrenewed task-source reservations expire");
    }

    private static LiveMatchProfile profile(Observation o) {
        LiveMatchProfile p = new LiveMatchProfile(UUID.randomUUID().toString()); observe(p, o); return p;
    }
    private static void observe(LiveMatchProfile p, Observation o) {
        LocalMap map = new LocalMap(); map.observe(o, Point.ZERO, null);
        p.observe(o, map, new MapSyncManager.Dimensions(0, 0, false, false));
    }
    private static Observation observation(int teamSize, int steps, int step, int blocks, boolean hazard, boolean disabled) {
        List<Percept> p = new ArrayList<>(List.of(new Percept("name", new Identifier("server-observer")),
                new Percept("team", new Identifier("Blue")), new Percept("teamSize", new Numeral(teamSize)),
                new Percept("steps", new Numeral(steps)), new Percept("step", new Numeral(step)),
                new Percept("energy", new Numeral(100)), new Percept("deactivated", new Identifier(Boolean.toString(disabled))),
                MapTeamTest.role(5), new Percept("role", new Identifier("worker")),
                MapTeamTest.thing(1, 0, "dispenser", "b0"), MapTeamTest.thing(2, 0, "entity", "Enemy")));
        ParameterList shape = new ParameterList();
        for (int i = 0; i < blocks; i++) shape.add(new Function("req", new Numeral(-1), new Numeral(i), new Identifier("b0")));
        if (blocks > 0) p.add(new Percept("task", new Identifier("demand"), new Numeral(999), new Numeral(100), shape));
        if (hazard) p.add(MapTeamTest.thing(3, 0, "marker", "clear"));
        return new Observation(p);
    }
}
