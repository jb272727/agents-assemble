package massim.javaagents.agents;

import eis.iilang.*;
import massim.eismassim.entities.ScenarioEntity;
import massim.javaagents.MailService;
import massim.protocol.data.Position;
import massim.protocol.messages.*;
import massim.protocol.messages.scenario.*;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** Runs the client against the supplied server engine in-process, without sockets or extra dependencies. */
public final class TurtleAgentTest {
    public static void main(String[] args) throws Exception {
        PrintStream output = System.out;
        try {
            if (!Boolean.getBoolean("turtle.tests.verbose")) System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            armorAndFailedActions();
            blockHandoffs();
            collectionBeforeDetachAcknowledgement();
            queuedBlockRequests();
            queuedSameSideRequests();
            cancelledDeferredHandoff();
            deactivatedDeferredHandoffs();
            alternateRebuildAndFixedTypes();
            firstDispenserHintAndLifecycle();
            mapTeamBoundaries();
            prepareStation();
            deactivationRecovery();
            anticGuard();
            stationaryEnemyAndOpeningPressure();
            baitGuard();
            baitRequiresVisibleReturnReserve();
            baitMovementAndHandoff();
            diggerWithShell();
            externallyDraggedTurtle();
        } finally { System.setOut(output); }
        System.out.println("Turtle formation, collisions, handoffs, lifecycle, reactive guard, safe baiting, and digger checks passed.");
    }

    private static void stationaryEnemyAndOpeningPressure() throws Exception {
        World world = new World(true, true);
        world.mail.turtles().configurePolicy(new JSONObject().put("activity-based-release", true));
        world.camp(3);
        Position center = world.position();
        Set<Point> initialShell = world.shell();
        Direction opening = Arrays.stream(Direction.values()).filter(d -> !initialShell.contains(d.offset)).findFirst().orElseThrow();
        call(world.grid, "moveWithoutAttachments", world.enemy,
                Position.of(center.x + 2 * opening.offset.x(), center.y + 2 * opening.offset.y()));
        for (int i = 0; i < 22; i++) world.tick();
        check(world.agent.routineRelease(world.step), "A stationary enemy away from the protected opening must not hold a post indefinitely");
        Set<Point> currentShell = world.shell();
        opening = Arrays.stream(Direction.values()).filter(d -> !currentShell.contains(d.offset)).findFirst().orElseThrow();
        call(world.grid, "moveWithoutAttachments", world.enemy,
                Position.of(center.x + opening.offset.x(), center.y + opening.offset.y()));
        for (int i = 0; i < 3; i++) world.tick();
        check(!world.agent.routineRelease(world.step), "An enemy blocking the opening must retain the post even when rotation is blocked");
    }

    private static void externallyDraggedTurtle() throws Exception {
        World world = new World(2, true);
        world.camp(3); world.tick();
        Direction side = Direction.toward(world.shell().iterator().next());
        Object customer = world.attachCustomer(side); // Deliberately violate the bank protocol.
        check(call(world.state, "handleMoveAction", customer, List.of("s")).equals("success"), "Reproduce external friendly drag");
        Map<?, ?> snapshots = (Map<?, ?>) call(world.simulation, "preStep", world.step);
        RequestActionMessage snapshot = (RequestActionMessage) snapshots.get("Turtle");
        snapshot.updateIdAndDeadline(world.step, System.currentTimeMillis() + 2000);
        List<Percept> current = new ArrayList<>(world.initial); current.add(new Percept("simStart"));
        current.addAll(world.bridge.snapshot(new StepPercept(snapshot.makeContent())));
        world.agent.setPercepts(current, world.previous); world.agent.prepareStep();
        Position actual = world.position();
        check(world.agent.bankPosition().equals(new Point(actual.x - 10, actual.y - 10)),
                "A shared attachment drag must not leave the turtle's pose behind");
    }

    private static void armorAndFailedActions() throws Exception {
        for (boolean antic : new boolean[]{false, true}) {
            World world = new World(antic, true);
            world.failOnce.addAll(Set.of("adopt", "request", "attach", "rotate", "move"));
            world.camp(antic ? 3 : 4);
            check(world.failOnce.isEmpty(), "Every injected failure must be exercised and recovered");
            int size = antic ? 3 : 4;
            check(Collections.frequency(world.actions, "request") == size + 1
                    && Collections.frequency(world.actions, "attach") == size + 1
                    && Collections.frequency(world.actions, "rotate") == size,
                    "Clear-space formation must use one request/attach per block and one fewer rotations, plus injected retries");
            int blocks = world.attachments().size();
            for (int i = 0; i < 3; i++) check(world.tick().getName().equals("skip"), "An undisturbed turtle must sit");
            check(world.attachments().size() == blocks, "Guarding must retain armor");
            Object block = world.attachments().iterator().next();
            Position blockPosition = (Position) call(block, "getPosition");
            call(world.enemy, "setRole", call(call(world.grid, "entities"), "getRole", "digger"));
            call(world.grid, "moveWithoutAttachments", world.enemy, Position.of(14, 10));
            Position enemyPosition = (Position) call(world.enemy, "getPosition");
            check(call(world.state, "handleClearAction", world.enemy, blockPosition.relativeTo(enemyPosition)).equals("failed_target"),
                    "Actual server must protect attached turtle armor");
            check(world.attachments().size() == blocks, "Enemy clearing must leave the armor intact");
        }
    }

    private static void blockHandoffs() throws Exception {
        for (boolean antic : new boolean[]{false, true}) {
            for (Direction side : Direction.values()) {
                World world = new World(antic, true);
                int size = antic ? 3 : 4;
                world.camp(size);
                Set<Point> shell = world.shell();
                if (!shell.contains(side.offset)) {
                    world.request("Friend", "hole", side.offset);
                    world.untilStatus(world.friend, "unavailable", "hole", 2);
                    check(world.attachments().size() == size, "An opening is not a block available to donate");
                    continue;
                }
                RecordingAgent hostile = new RecordingAgent("Hostile", world.mail);
                call(world.mail, "registerAgent", hostile, "Enemy");
                world.request("Hostile", "hostile", side.offset);
                check(world.tick().getName().equals("skip"), "Only teammates may request blocks");
                world.request("Friend", "invalid", Point.ZERO);
                world.untilStatus(world.friend, "invalid_tile", "invalid", 2);

                world.failOnce.add("detach");
                world.request("Friend", "one", side.offset);
                world.request("Friend", "one", side.offset);
                expect(world.tick(), "detach", side.name);
                check(world.attachments().size() == size && !world.friend.received("released", "one"),
                        "A failed detach must not lose armor or announce a handoff");
                world.untilStatus(world.friend, "released", "one", 4);
                check(world.position().equals(world.dispenser) && world.attachments().size() == size - 1,
                        "Detach exactly the requested block while staying on D");
                for (int i = 0; i < 65; i++) {
                    check(world.tick().getName().equals("skip") && world.position().equals(world.dispenser),
                            "Wait for physical collection without moving, rotating, timing out, or reattaching the donation");
                }
                world.takeBlock(side);
                world.failOnce.addAll(Set.of("move", "request", "attach"));
                world.untilStatus(world.friend, "rebuilt", "one", 30);
                check(world.position().equals(world.dispenser) && world.shell().equals(shell),
                        "Automatically refill and restore the original shell, including the decoy's opening");
                check(world.failOnce.isEmpty(), "Refill must recover from failed movement, request, and attach");
                world.request("Friend", "one", side.offset);
                check(world.tick().getName().equals("skip") && world.attachments().size() == size,
                        "Replaying a completed token must not donate a second block");
                Point different = side.offset.rotate(true);
                world.request("Friend", "one", different);
                world.untilStatus(world.friend, "invalid_token", "one", 2);
                check(world.attachments().size() == size, "A token cannot be reused for another tile");
            }
        }
    }

    private static void queuedBlockRequests() throws Exception {
        for (int variant = 0; variant < 3; variant++) {
            World world = new World(variant, true);
            int size = variant == 0 ? 4 : 3;
            world.camp(size);
            Set<Point> original = world.shell();
            List<Direction> sides = Arrays.stream(Direction.values()).filter(d -> original.contains(d.offset)).toList();
            RecordingAgent other = new RecordingAgent("OtherFriend", world.mail);
            call(world.mail, "registerAgent", other, "MG");
            world.alignCustomers(other);
            world.request("Friend", "one", sides.get(0).offset);
            world.untilStatus(world.friend, "released", "one", 4);
            for (int i = 1; i < sides.size(); i++) {
                String token = i == 1 ? "one" : "extra-" + i; // Same token, different sender.
                world.request("OtherFriend", token, sides.get(i).offset);
                world.untilStatus(other, "queued", token, 2);
            }
            int beforeCollection = world.actions.size();
            for (int i = 0; i < sides.size(); i++) {
                if (i > 0) {
                    String token = i == 1 ? "one" : "extra-" + i;
                    if (i == 1) world.failOnce.add("detach");
                    world.untilStatus(other, "released", token, 4);
                }
                check(world.position().equals(world.dispenser) && world.attachments().size() == size - i - 1,
                        "Serve queued customers from remaining stock without refilling or leaving D");
                check(!world.agent.routineRelease(world.step), "Deferred replenishment must prevent routine retirement");
                Object customer = world.takeBlock(sides.get(i));
                for (int move = 0; move < 2; move++) check(call(world.state, "handleMoveAction", customer,
                        List.of(sides.get(i).name)).equals("success"), "Collected blocks must leave room for later replenishment");
            }
            check(world.actions.subList(beforeCollection, world.actions.size()).stream()
                    .allMatch(a -> a.equals("detach") || a.equals("skip")), "No replenishment actions before all queued stock is collected");
            check(!world.friend.received("rebuilt", "one"), "Deferred stock must not be reported replenished early");
            world.failOnce.addAll(Set.of("move", "request", "attach"));
            world.untilStatus(world.friend, "rebuilt", "one", 80);
            world.camp(size);
            check(world.shell().equals(original), "Replenish every donated side and preserve the original opening");
            check(world.failOnce.isEmpty(), "Deferred replenishment must recover from failed actions");
            for (int i = 1; i < sides.size(); i++) check(other.received("rebuilt", i == 1 ? "one" : "extra-" + i),
                    "Every deferred handoff must receive its completion status");
        }
    }

    private static void queuedSameSideRequests() throws Exception {
        // Queue the second request while the same side is still owned, before detachment is reconciled.
        World queued = new World(false, true);
        queued.camp(4);
        queued.request("Friend", "first", Direction.E.offset);
        queued.request("Friend", "second", Direction.E.offset);
        queued.request("Friend", "third", Direction.N.offset);
        expect(queued.tick(), "detach", "e");
        queued.untilStatus(queued.friend, "released", "first", 3);
        Object firstCustomer = queued.takeBlock(Direction.E);
        for (int i = 0; i < 3; i++) check(call(queued.state, "handleMoveAction", firstCustomer, List.of("e")).equals("success"),
                "Move the first customer clear of the next pickup");
        int beforeNext = queued.actions.size();
        queued.untilStatus(queued.friend, "released", "third", 4);
        check(!queued.friend.received("rebuilt", "first") && queued.actions.subList(beforeNext, queued.actions.size())
                .stream().allMatch(a -> a.equals("detach") || a.equals("skip")),
                "A request for depleted stock must not block another customer's available side");
        Object thirdCustomer = queued.takeBlock(Direction.N);
        for (int i = 0; i < 2; i++) check(call(queued.state, "handleMoveAction", thirdCustomer, List.of("n")).equals("success"),
                "Move the collected north block clear of replenishment");
        queued.untilStatus(queued.friend, "rebuilt", "first", 20);
        queued.untilStatus(queued.friend, "released", "second", 4);
        queued.takeBlock(Direction.E);
        queued.untilStatus(queued.friend, "rebuilt", "second", 20);
        check(queued.attachments().size() == 4, "A queued request for depleted stock must wait for replenishment");
    }

    private static void cancelledDeferredHandoff() throws Exception {
        World world = new World(false, true);
        world.camp(4);
        world.request("Friend", "first", Direction.E.offset);
        world.untilStatus(world.friend, "released", "first", 4);
        world.request("Friend", "second", Direction.N.offset);
        world.untilStatus(world.friend, "queued", "second", 2);
        world.takeBlock(Direction.E);
        world.untilStatus(world.friend, "released", "second", 4);
        world.mail.sendMessage(new Percept("turtleCancel", new Identifier("second")), "Turtle", "Friend");
        world.untilStatus(world.friend, "cancelled", "second", 6);
        world.untilStatus(world.friend, "rebuilt", "first", 20);
        check(world.attachments().size() == 4, "Reclaim a cancelled donation and still replenish the earlier collection");
    }

    private static void deactivatedDeferredHandoffs() throws Exception {
        World world = new World(false, true);
        world.camp(4);
        world.request("Friend", "first", Direction.E.offset);
        world.untilStatus(world.friend, "released", "first", 4);
        world.request("Friend", "second", Direction.N.offset);
        world.untilStatus(world.friend, "queued", "second", 2);
        world.takeBlock(Direction.E);
        world.untilStatus(world.friend, "released", "second", 4);
        call(world.entity, "decreaseEnergy", 100);
        check(world.tick().getName().equals("skip"), "Deactivation takes priority over queued service");
        check(world.friend.received("cancelled", "first") && world.friend.received("cancelled", "second"),
                "Deactivation must cancel active and deferred handoffs");
        world.camp(4);
    }

    private static void collectionBeforeDetachAcknowledgement() throws Exception {
        World world = new World(false, true);
        world.camp(4);
        world.request("Friend", "early", Direction.E.offset);
        expect(world.tick(), "detach", "e");
        Object customer = world.attachCustomer(Direction.E);
        check(world.tick().getName().equals("skip") && world.friend.received("released", "early"),
                "Confirm our successful detach even if the block is already attached to a friendly in that snapshot");
        check(call(world.state, "handleMoveAction", customer, List.of("e")).equals("success"), "Customer moves the shared handoff tile clear");
        int start = world.actions.size();
        world.untilStatus(world.friend, "rebuilt", "early", 20);
        List<String> rebuilding = world.actions.subList(start, world.actions.size()).stream().filter(a -> !a.equals("skip")).toList();
        check(rebuilding.equals(List.of("move", "request", "attach", "move")),
                "An unobstructed refill needs exactly two one-cell moves, one request, and one attachment; got " + rebuilding);
    }

    private static void alternateRebuildAndFixedTypes() throws Exception {
        World world = new World(false, false);
        call(call(world.grid, "dispensers"), "create", world.dispenser, "b1");
        world.camp(4);
        check(world.attachments().stream().allMatch(block -> {
            try { return call(block, "getBlockType").equals("b1"); } catch (Exception e) { throw new RuntimeException(e); }
        }), "Every block from this dispenser must have its fixed b1 type");
        call(call(world.grid, "obstacles"), "create", Position.of(11, 12)); // Blocks the direct southern refill pose.
        world.request("Friend", "north", Direction.N.offset);
        world.untilStatus(world.friend, "released", "north", 4);
        world.takeBlock(Direction.N);
        world.failOnce.add("rotate");
        world.untilStatus(world.friend, "rebuilt", "north", 30);
        check(world.failOnce.isEmpty(), "Find another refill orientation and reconcile failed rotations");
        for (Object block : world.attachments()) check(call(block, "getBlockType").equals("b1"), "Refill with the same fixed block type");

        world.request("Friend", "vanished", Direction.W.offset);
        world.untilStatus(world.friend, "released", "vanished", 4);
        call(call(world.grid, "getUniqueAttachable", Position.of(10, 10)), "destroy");
        world.untilStatus(world.friend, "rebuilt", "vanished", 20);
        check(world.attachments().size() == 4, "An observed empty handoff tile must trigger rebuilding without a completion message");
    }

    private static void firstDispenserHintAndLifecycle() throws Exception {
        World world = new World(false, false);
        world.tick(); // Role adoption; no dispenser has been seen yet.
        world.dispenser = Position.of(18, 10);
        call(call(world.grid, "dispensers"), "create", world.dispenser, "b0");
        call(call(world.grid, "dispensers"), "create", Position.of(11, 10), "b1");
        world.mail.sendMessage(TurtleMessages.dispenserHint(world.friend.mapLocation(new Point(4, 0)).orElseThrow(), "b0"), "Turtle", "Friend");
        world.camp(4); // Must honor the first aligned hint instead of switching to the newly visible closer dispenser.
        Percept oldHint = TurtleMessages.dispenserHint(world.friend.mapLocation(new Point(4, 0)).orElseThrow(), "b0");
        world.agent.setPercepts(List.of(new Percept("simEnd")), world.previous);
        world.previous = List.of(new Percept("simEnd"));
        check(world.agent.step() == null, "No action after simEnd");
        world.initialize(true);
        world.mail.sendMessage(oldHint, "Turtle", "Friend");
        world.camp(4);
        check(world.position().equals(Position.of(11, 10)), "A new simulation must forget the old dispenser and pose");

        World early = new World(false, false);
        early.dispenser = Position.of(18, 10);
        call(call(early.grid, "dispensers"), "create", early.dispenser, "b0");
        early.mail.sendMessage(TurtleMessages.dispenserHint(early.friend.mapLocation(new Point(4, 0)).orElseThrow(), "b0"), "Turtle", "Friend");
        early.camp(4); // Mail delivered before the first step must survive initialization.
    }

    private static void mapTeamBoundaries() throws Exception {
        World world = new World(false, true);
        world.camp(4);
        RecordingAgent unaligned = new RecordingAgent("Unaligned", world.mail);
        call(world.mail, "registerAgent", unaligned, "MG");
        world.request("Unaligned", "outside", Direction.E.offset);
        check(world.tick().getName().equals("skip") && world.attachments().size() == 4 && unaligned.messages.isEmpty(),
                "Sharing the faction must not authorize a shell-block request");
        world.request("Friend", "old-team", Direction.E.offset);
        world.friend.endMapSimulation();
        check(world.tick().getName().equals("skip") && world.attachments().size() == 4,
                "A queued request must lose authorization when its map simulation ends");

        World raw = new World(false, false);
        raw.mail.sendMessage(new Percept("dispenserHint", new Numeral(8), new Numeral(0), new Identifier("b0")), "Turtle", "Friend");
        call(call(raw.grid, "dispensers"), "create", raw.dispenser, "b1");
        raw.camp(4);
        check(raw.position().equals(Position.of(11, 10)), "An unframed legacy location hint must be ignored");
    }

    private static void prepareStation() throws Exception {
        World world = new World(false, true);
        call(call(world.grid, "obstacles"), "create", Position.of(12, 10));
        world.camp(4);
        check(world.actions.contains("clear"), "Make room for the final footprint before collecting armor");
    }

    private static void deactivationRecovery() throws Exception {
        World world = new World(false, true);
        world.camp(4);
        call(world.entity, "decreaseEnergy", 100);
        check(world.attachments().isEmpty(), "Deactivation must release the old armor in the actual server");
        check(world.tick().getName().equals("skip"), "A deactivated turtle must not act");
        world.camp(4);
    }

    private static void anticGuard() throws Exception {
        Set<Point> armor = Set.of(Direction.N.offset, Direction.S.offset, Direction.W.offset); // East opening.
        check(guard(armor, "MG", 1, thing(2, 0, "MG")).getName().equals("skip"), "Ignore friendly approaches");
        Action action = guard(armor, "MG", 1, thing(2, 0, "Enemy"));
        expect(action, "rotate", "cw");
        action = guard(armor, "MG", 1, thing(2, 0, "Enemy"), thing(0, 2, "Enemy"));
        expect(action, "rotate", "ccw");
        check(guard(armor, "MG", 1, thing(1, 0, "Enemy")).getName().equals("skip"),
                "Cannot rotate a block into an enemy already occupying the gap");
        check(guard(armor, "MG", 1, thing(4, 0, "Enemy")).getName().equals("skip"), "Do not rotate for an unreachable opening");
        check(guard(armor, "MG", 3, thing(2, 0, "Enemy")).getName().equals("rotate"),
                "Choose a legal best-effort rotation even when a fast enemy can reach every opening");

        World world = new World(true, true);
        world.camp(3);
        Position center = world.position();
        Set<Position> occupied = new HashSet<>();
        for (Object block : world.attachments()) occupied.add((Position) call(block, "getPosition"));
        Direction gap = Arrays.stream(Direction.values()).filter(d -> !occupied.contains(
                Position.of(center.x + d.offset.x(), center.y + d.offset.y()))).findFirst().orElseThrow();
        call(world.grid, "moveWithoutAttachments", world.enemy,
                Position.of(center.x + 2 * gap.offset.x(), center.y + 2 * gap.offset.y()));
        world.failOnce.add("rotate");
        check(world.tick().getName().equals("rotate"), "Actual decoy must react to an approaching enemy");
        int failedTurn = world.step - 1;
        check(world.tick().getName().equals("rotate"), "Failed rotation must preserve the true armor and be retried");
        Set<Position> after = new HashSet<>();
        for (Object block : world.attachments()) after.add((Position) call(block, "getPosition"));
        check(after.contains(Position.of(center.x + gap.offset.x(), center.y + gap.offset.y()))
                && !after.equals(occupied), "A successful rotation must put armor in the former opening");
        call(world.grid, "moveWithoutAttachments", world.enemy, Position.of(25, 25));
        world.tick();
        int successfulTurn = failedTurn + 1;
        check(!world.agent.routineRelease(successfulTurn + 10) && world.agent.routineRelease(successfulTurn + 11),
                "A confirmed enemy-driven rotation must commit the next ten full simulation turns");
        Direction donation = Direction.toward(world.shell().iterator().next());
        world.request("Friend", "arriving-during-release", donation.offset);
        check(!world.agent.routineRelease(successfulTurn + 11),
                "An aligned bank request waiting in the inbox must prevent routine retirement");
        world.untilStatus(world.friend, "released", "arriving-during-release", 4);
    }

    private static Action guard(Set<Point> armor, String team, int speed, Percept... extra) {
        Observation observation = guardObservation(armor, team, speed, 5, extra);
        LocalMap map = new LocalMap();
        map.observeFootprint(observation, Point.ZERO, armor);
        return TurtleAnticGuard.react(observation, map, Point.ZERO, armor);
    }

    private static Observation guardObservation(Set<Point> armor, String team, int speed, int vision, Percept... extra) {
        List<Percept> percepts = new ArrayList<>(List.of(new Percept("team", new Identifier(team)),
                new Percept("role", new Identifier("constructor")),
                new Percept("role", new Identifier("constructor"), new Numeral(vision),
                        new ParameterList(new Identifier("move"), new Identifier("rotate")),
                        new ParameterList(new Numeral(speed)), new Numeral(.3), new Numeral(1))));
        for (Point point : armor) {
            percepts.add(new Percept("thing", new Numeral(point.x()), new Numeral(point.y()), new Identifier("block"), new Identifier("b0")));
        }
        percepts.addAll(List.of(extra));
        return new Observation(percepts);
    }

    private static Action bait(Set<Point> armor, Point dispenser, int speed, Percept... extra) {
        return baitWithVision(armor, dispenser, speed, 5, extra);
    }

    private static Action baitWithVision(Set<Point> armor, Point dispenser, int speed, int vision, Percept... extra) {
        Observation observation = guardObservation(armor, "MG", speed, vision, extra);
        LocalMap map = new LocalMap();
        map.observeFootprint(observation, Point.ZERO, armor);
        return new TurtleAntic2("Turtle", new MailService()).guard(observation, map, Point.ZERO, dispenser, armor);
    }

    private static void baitGuard() {
        Set<Point> armor = Set.of(Direction.N.offset, Direction.S.offset, Direction.W.offset); // East opening.
        for (Direction gap : Direction.values()) {
            Set<Point> shell = new HashSet<>();
            for (Direction side : Direction.values()) if (side != gap) shell.add(side.offset);
            expect(bait(shell, Point.ZERO, 1), "move", Direction.toward(Point.ZERO.subtract(gap.offset)).name);
            expect(bait(shell, gap.offset, 3), "move", gap.name);
        }
        expect(bait(armor, Point.ZERO, 1, thing(2, 0, "Enemy")), "rotate", "cw");
        check(bait(armor, Point.ZERO, 1, thing(2, 1, "Enemy")).getName().equals("skip"),
                "Do not depart when an enemy can take a return shell tile across two actions, even if the gap is safe now");
        check(bait(armor, Point.ZERO, 1, thing(2, 1, "MG")).getName().equals("skip"),
                "Friendly movement also threatens return tiles");
        check(baitWithVision(armor, Point.ZERO, 3, 7, thing(3, 2, "Enemy")).getName().equals("skip"),
                "Use the fastest advertised role for the two-action return reserve");
        check(bait(armor, Point.ZERO, 1, thing(-3, 0, "MG")).getName().equals("skip"),
                "A safe return alone is insufficient if someone can take an outgoing shell cell");
        check(bait(armor, Point.ZERO, 1, new Percept("thing", new Numeral(-2), new Numeral(0),
                new Identifier("obstacle"), new Identifier(""))).getName().equals("skip"),
                "Check the entire outgoing shell, not only the turtle's destination");
        check(bait(armor, Point.ZERO, 1, new Percept("thing", new Numeral(2), new Numeral(1),
                new Identifier("block"), new Identifier("b0"))).getName().equals("skip"),
                "A potentially carried block can intrude even if its owner is outside vision");
        expect(bait(armor, Direction.E.offset, 1, thing(2, 2, "MG")), "move", "e");
        check(bait(armor, Direction.E.offset, 1, thing(2, 1, "MG")).getName().equals("skip"),
                "Recheck every returning shell cell before moving back onto D");
        check(bait(armor, Direction.E.offset, 1, thing(1, 0, "Enemy")).getName().equals("skip"),
                "An occupied D forbids both return and rotation into it");
        expect(bait(armor, Direction.E.offset, 1, thing(2, 0, "Enemy")), "rotate", "cw");
    }

    private static void baitRequiresVisibleReturnReserve() throws Exception {
        Set<Point> armor = Set.of(Direction.N.offset, Direction.S.offset, Direction.W.offset);
        check(bait(armor, Point.ZERO, 3).getName().equals("skip"),
                "An empty five-cell view cannot prove that an unseen speed-three agent cannot block the return");
        expect(baitWithVision(armor, Point.ZERO, 3, 7), "move", "w");
        check(bait(armor, Direction.E.offset, 4).getName().equals("skip"),
                "An uncertain return also stays put when a return cell is reachable from outside vision");

        World world = new World(2, true);
        world.camp(3);
        for (int i = 0; i < 3; i++) {
            check(world.tick().getName().equals("skip") && world.position().equals(world.dispenser),
                    "The standard constructor must stay on D when visibility cannot establish a safe round trip");
        }
        Set<Point> shell = world.shell();
        Direction gap = Arrays.stream(Direction.values()).filter(d -> !shell.contains(d.offset)).findFirst().orElseThrow();
        call(world.grid, "moveWithoutAttachments", world.enemy,
                Position.of(world.dispenser.x + 2 * gap.offset.x(), world.dispenser.y + 2 * gap.offset.y()));
        check(world.tick().getName().equals("rotate") && world.position().equals(world.dispenser),
                "Suppressing uncertain baiting must preserve reactive rotation at D");
        call(world.grid, "moveWithoutAttachments", world.enemy, Position.of(30, 30));
        // A fully observed obstacle boundary rules out reachable unseen origins.
        for (int x = -4; x <= 4; x++) {
            for (int y = -4; y <= 4; y++) {
                if (Math.abs(x) + Math.abs(y) == 4) {
                    call(call(world.grid, "obstacles"), "create", Position.of(world.dispenser.x + x, world.dispenser.y + y));
                }
            }
        }
        check(world.tick().getName().equals("move") && !world.position().equals(world.dispenser),
                "A verified obstacle boundary can establish a safe departure with standard vision");
        check(world.tick().getName().equals("move") && world.position().equals(world.dispenser),
                "Return immediately after a departure whose full return reserve was established");

        World visible = new World(2, true, 7);
        visible.camp(3);
        Set<Point> visibleShell = visible.shell();
        Direction visibleGap = Arrays.stream(Direction.values()).filter(d -> !visibleShell.contains(d.offset)).findFirst().orElseThrow();
        call(visible.grid, "moveWithoutAttachments", visible.enemy,
                Position.of(visible.dispenser.x + 5 * visibleGap.offset.x(), visible.dispenser.y + 5 * visibleGap.offset.y()));
        check(visible.tick().getName().equals("skip") && visible.position().equals(visible.dispenser),
                "Stay on D when departure is clear but an observed enemy can block the subsequent return");
    }

    private static void baitMovementAndHandoff() throws Exception {
        // Extra vision makes the complete two-action return reserve observable.
        World world = new World(2, true, 7);
        world.camp(3);
        Set<Point> shell = world.shell();
        Direction gap = Arrays.stream(Direction.values()).filter(d -> !shell.contains(d.offset)).findFirst().orElseThrow();
        Direction out = Direction.toward(Point.ZERO.subtract(gap.offset));
        world.failOnce.add("move");
        expect(world.tick(), "move", out.name);
        check(world.position().equals(world.dispenser), "A failed departure must leave the recorded pose at D");
        expect(world.tick(), "move", out.name);
        check(call(world.grid, "isUnblocked", world.dispenser).equals(true),
                "Stepping opposite the opening must leave D empty for baiting");
        check(world.shell().equals(shell), "The three direct attachments travel intact");
        world.failOnce.add("move");
        expect(world.tick(), "move", gap.name);
        check(!world.position().equals(world.dispenser), "A failed return must preserve the away pose");
        expect(world.tick(), "move", gap.name);
        check(world.position().equals(world.dispenser), "Retry the return before another bait move");

        call(world.grid, "moveWithoutAttachments", world.enemy,
                Position.of(world.dispenser.x + 2 * gap.offset.x(), world.dispenser.y + 2 * gap.offset.y()));
        world.failOnce.add("rotate");
        check(world.tick().getName().equals("rotate") && world.position().equals(world.dispenser),
                "Incoming enemies take reactive rotation priority over bait movement");
        check(world.tick().getName().equals("rotate"), "Bait variant must retry failed reactive rotations");
        call(world.grid, "moveWithoutAttachments", world.enemy, Position.of(30, 30));

        Set<Point> rotatedShell = world.shell();
        Direction donation = Arrays.stream(Direction.values()).filter(d -> rotatedShell.contains(d.offset)).findFirst().orElseThrow();
        world.request("Friend", "bait-donation", donation.offset);
        expect(world.tick(), "detach", donation.name);
        world.untilStatus(world.friend, "released", "bait-donation", 4);
        world.takeBlock(donation);
        world.untilStatus(world.friend, "rebuilt", "bait-donation", 30);
        check(world.attachments().size() == 3, "The bait variant must retain the donation and refill protocol");
        for (int i = 0; i < 6 && !world.position().equals(world.dispenser); i++) world.tick();
        check(world.position().equals(world.dispenser), "Resume baiting with a return to D after rebuilding");

        // A new obstruction after departure must never fall through to the generic return route.
        World blocked = new World(2, true, 7);
        blocked.camp(3);
        check(blocked.tick().getName().equals("move"), "Open the bait position before introducing a new occupant");
        Position home = blocked.dispenser;
        call(blocked.grid, "moveWithoutAttachments", blocked.enemy, home);
        check(blocked.tick().getName().equals("skip") && !blocked.position().equals(home),
                "When D is occupied, do not attempt a blocked return or rotate into the occupant");
        call(blocked.grid, "moveWithoutAttachments", blocked.enemy, Position.of(30, 30));
        check(blocked.tick().getName().equals("move") && blocked.position().equals(home), "Resume return after the obstruction leaves");

        world.agent.setPercepts(List.of(new Percept("simEnd")), world.previous);
        world.previous = List.of(new Percept("simEnd"));
        check(world.agent.step() == null, "Bait variant resets after simEnd");
        world.initialize(true);
        world.camp(3);
        check(world.tick().getName().equals("move"), "Baiting resumes in the new simulation without a stale away pose");
    }

    private static void diggerWithShell() throws Exception {
        World world = new World(true, true);
        world.camp(3);
        check(call(world.state, "handleAdoptAction", world.entity, "digger").equals("success"),
                "A constructor can adopt digger while holding the shell in a role zone");
        check(world.attachments().size() == 3 && call(world.entity, "isActionAvailable", "rotate").equals(true)
                && call(world.entity, "isActionAvailable", "clear").equals(true)
                && call(world.entity, "isActionAvailable", "attach").equals(false),
                "Digger keeps armor and rotation/clear, but cannot rebuild attachments");
        check(call(world.entity, "getCurrentSpeed").equals(0), "A loaded digger has configured speed zero");
        check(call(world.state, "handleMoveAction", world.entity, List.of("s")).equals("success"),
                "The bundled engine still allows the first movement step even at speed zero");
        check(call(world.state, "handleAdoptAction", world.entity, "constructor").equals("failed_location"),
                "Rebuilding requires returning to a role zone, rather than adopting anywhere");
        check(call(world.state, "handleRotateAction", world.entity, true).equals("success"),
                "A loaded digger can rotate its intact shell");
        Position center = world.position();
        call(world.grid, "moveWithoutAttachments", world.enemy, Position.of(center.x + 5, center.y));
        int enemyEnergy = (Integer) call(world.enemy, "getEnergy");
        int turtleEnergy = (Integer) call(world.entity, "getEnergy");
        check(call(world.state, "handleClearAction", world.entity, Position.of(5, 0)).equals("success")
                && (Integer) call(world.enemy, "getEnergy") < enemyEnergy
                && (Integer) call(world.entity, "getEnergy") < turtleEnergy,
                "An armored digger can damage a distant enemy, spending its own energy");
    }

    private static Percept thing(int x, int y, String team) {
        return new Percept("thing", new Numeral(x), new Numeral(y), new Identifier("entity"), new Identifier(team));
    }

    private static void expect(Action action, String name, String parameter) {
        check(action.getName().equals(name) && Observation.value(action.getParameters().get(0)).equals(parameter),
                "Expected " + name + "(" + parameter + ") but got " + action);
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private static final class Bridge extends ScenarioEntity {
        Bridge() { super("test", "localhost", 0, "", ""); }
        List<Percept> initial(SimStartMessage message) { return simStartToIIL(message); }
        Collection<Percept> snapshot(RequestActionMessage message) { return requestActionToIIL(message); }
    }

    private static final class RecordingAgent extends Agent {
        final List<Percept> messages = new ArrayList<>();
        RecordingAgent(String name, MailService mail) { super(name, mail); }
        @Override public void handleMessage(Percept message, String sender) { messages.add(message); }
        @Override public void handlePercept(Percept percept) {}
        @Override public Action step() { return null; }
        boolean received(String status, String token) {
            return messages.stream().anyMatch(p -> p.getName().equals("turtleBlockStatus")
                    && Observation.value(p.getParameters().get(0)).equals(token)
                    && Observation.value(p.getParameters().get(1)).equals(status));
        }
    }

    private static final class World {
        final MailService mail = new MailService();
        final TurtleAnt agent;
        final RecordingAgent friend = new RecordingAgent("Friend", mail);
        final Bridge bridge = new Bridge();
        final Set<String> failOnce = new HashSet<>();
        final List<String> actions = new ArrayList<>();
        final int constructorVision;
        Object simulation, state, grid, entity, enemy;
        Position dispenser;
        List<Percept> initial, previous = List.of();
        final List<RecordingAgent> customers = new ArrayList<>();
        int step;

        World(boolean antic, boolean station) throws Exception {
            this(antic ? 1 : 0, station);
        }

        World(int variant, boolean station) throws Exception {
            this(variant, station, 5);
        }

        World(int variant, boolean station, int constructorVision) throws Exception {
            this.constructorVision = constructorVision;
            agent = switch (variant) {
                case 1 -> new TurtleAntic("Turtle", mail);
                case 2 -> new TurtleAntic2("Turtle", mail);
                default -> new TurtleAnt("Turtle", mail);
            };
            call(mail, "registerAgent", agent, "MG");
            call(mail, "registerAgent", friend, "MG");
            customers.add(friend);
            initialize(station);
        }

        void initialize(boolean station) throws Exception {
            Class.forName("massim.util.RNG").getMethod("initialize", long.class).invoke(null, 17L);
            JSONObject config = new JSONObject(Files.readString(Path.of("final_project_artifacts/cse431prelim.json")))
                    .getJSONArray("match").getJSONObject(0);
            JSONArray roles = new JSONArray(Files.readString(Path.of("server/conf/sim/roles/standard.json")));
            for (int i = 0; i < roles.length(); i++) {
                JSONObject role = roles.getJSONObject(i);
                if (role.getString("name").equals("constructor")) role.put("vision", constructorVision);
            }
            config.put("roles", roles);
            config.put("regulation", new JSONObject(Files.readString(Path.of("server/conf/sim/norms/standard.json")))).getJSONObject("regulation").put("chance", 0);
            config.put("grid", new JSONObject().put("width", 40).put("height", 40).put("instructions", new JSONArray())
                    .put("goals", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]")).put("moveProbability", 0))
                    .put("roleZones", new JSONObject().put("number", 0).put("size", new JSONArray("[1,1]"))));
            config.put("dispensers", new JSONArray("[0,0]"));
            config.put("entities", new JSONObject().put("standard", 1));
            config.put("randomFail", 0);
            config.getJSONObject("tasks").put("concurrent", 0);
            config.getJSONObject("events").put("chance", 0);
            Object friendlyTeam = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("MG");
            Object enemyTeam = Class.forName("massim.config.TeamConfig").getConstructor(String.class).newInstance("Enemy");
            call(friendlyTeam, "addAgent", "Turtle", "");
            call(enemyTeam, "addAgent", "Enemy", "");
            simulation = Class.forName("massim.game.Simulation").getConstructor().newInstance();
            Map<?, ?> starts = (Map<?, ?>) call(simulation, "init", 500, config, Set.of(friendlyTeam, enemyTeam));
            initial = bridge.initial((SimStartMessage) starts.get("Turtle"));
            state = call(simulation, "getState");
            grid = call(state, "grid");
            entity = call(call(grid, "entities"), "getByName", "Turtle");
            enemy = call(call(grid, "entities"), "getByName", "Enemy");
            call(grid, "moveWithoutAttachments", entity, Position.of(10, 10));
            call(grid, "moveWithoutAttachments", enemy, Position.of(30, 30));
            Object roleZone = Arrays.stream(Class.forName("massim.game.environment.zones.ZoneType").getEnumConstants())
                    .filter(e -> ((Enum<?>) e).name().equals("ROLE")).findFirst().orElseThrow();
            call(grid, "addZone", roleZone, Position.of(10, 10), 1);
            dispenser = Position.of(11, 10);
            if (station) call(call(grid, "dispensers"), "create", dispenser, "b0");
            step = 0;
            alignCustomers();
        }

        /** These physical handoff tests use simulated mailbox customers, not extra engine actors.
         * Establish their map frames explicitly; production discovery is tested separately
         * against real multi-agent EIS snapshots in MapTeamEngineTest.
         */
        void alignCustomers(RecordingAgent... additional) throws Exception {
            customers.addAll(List.of(additional));
            List<Agent> participants = new ArrayList<>();
            participants.add(agent); participants.addAll(customers);
            participants.forEach(Agent::endMapSimulation);
            participants.forEach(Agent::beginMapSimulation);
            List<Point> places = List.of(Point.ZERO, new Point(4, 0), new Point(0, 3));
            Position actual = position();
            Point local = new Point(actual.x - 10, actual.y - 10);
            for (int i = 0; i < participants.size(); i++) {
                Agent participant = participants.get(i);
                List<Percept> view = new ArrayList<>(List.of(new Percept("name", new Identifier(participant.getName())),
                        new Percept("team", new Identifier("MG")), new Percept("teamSize", new Numeral(participants.size())),
                        new Percept("step", new Numeral(step)), MapTeamTest.role(7), new Percept("role", new Identifier("worker"))));
                for (int j = 0; j < participants.size(); j++) {
                    Point relative = places.get(j).subtract(places.get(i));
                    view.add(MapTeamTest.thing(relative.x(), relative.y(), "entity", "MG"));
                }
                participant.shareMap(new Observation(view), new LocalMap(), local, Set.of());
            }
            check(mail.sameTeam("Turtle", "Friend"), "Handoff fixtures must establish verified map-team membership");
            initial = new ArrayList<>(initial);
            initial.removeIf(p -> p.getName().equals("teamSize"));
            initial.add(new Percept("teamSize", new Numeral(participants.size())));
        }

        Action tick() throws Exception {
            Map<?, ?> snapshots = (Map<?, ?>) call(simulation, "preStep", step);
            RequestActionMessage snapshot = (RequestActionMessage) snapshots.get("Turtle");
            snapshot.updateIdAndDeadline(step, System.currentTimeMillis() + 2000);
            snapshot = new StepPercept(snapshot.makeContent()); // The same JSON round trip as the network client.
            List<Percept> current = new ArrayList<>(initial);
            current.add(new Percept("simStart"));
            current.addAll(bridge.snapshot(snapshot));
            agent.setPercepts(current, previous);
            previous = current;
            Action action = agent.step();
            check(action != null, "Every new request needs an action");
            check(agent.step() == null, "Duplicate request must not execute twice");
            actions.add(action.getName());
            ActionMessage message = new ActionMessage(bridge.actionToJSON(step, action).getJSONObject("content"));
            if (failOnce.remove(action.getName())) {
                call(entity, "setNewAction", message);
                call(entity, "setLastActionResult", "failed_random");
            } else call(simulation, "step", step, Map.of("Turtle", message));
            step++;
            return action;
        }

        void camp(int count) throws Exception {
            for (int i = 0; i < 100; i++) {
                tick();
                if (position().equals(dispenser) && attachments().size() == count) {
                    if (!(agent instanceof TurtleAntic2)) tick();
                    return;
                }
            }
            throw new AssertionError("Turtle failed to camp: position=" + position() + " dispenser=" + dispenser
                    + " armor=" + attachments().size() + " actions=" + actions);
        }

        void untilStatus(RecordingAgent recipient, String status, String token, int turns) throws Exception {
            for (int i = 0; i < turns && !recipient.received(status, token); i++) tick();
            check(recipient.received(status, token), "Missing " + status + " status for " + token
                    + "; position=" + position() + " armor=" + attachments().size() + " actions=" + actions);
        }

        void request(String sender, String token, Point offset) {
            mail.sendMessage(TurtleMessages.requestBlock(token, offset.x(), offset.y()), "Turtle", sender);
        }

        Object takeBlock(Direction side) throws Exception {
            Object customer = attachCustomer(side);
            check(tick().getName().equals("skip") && position().equals(dispenser),
                    "Attachment without movement must not trigger rebuilding or transfer ownership back to the turtle");
            check(call(state, "handleMoveAction", customer, List.of(side.name)).equals("success"), "Friendly must carry the donated block away");
            return customer;
        }

        Object attachCustomer(Direction side) throws Exception {
            Object entities = call(grid, "entities");
            Object customer = call(entities, "create", Position.of(dispenser.x + 2 * side.offset.x(),
                    dispenser.y + 2 * side.offset.y()), "Customer" + step, "MG", call(entities, "getRole", "constructor"));
            String towardTurtle = Direction.toward(new Point(-side.offset.x(), -side.offset.y())).name;
            check(call(state, "handleAttachAction", customer, towardTurtle).equals("success"), "Friendly must attach the donated block");
            return customer;
        }

        Position position() throws Exception { return (Position) call(entity, "getPosition"); }
        @SuppressWarnings("unchecked") Set<Object> attachments() throws Exception {
            return (Set<Object>) call(entity, "collectAllAttachments", false);
        }
        Set<Point> shell() throws Exception {
            Set<Point> offsets = new HashSet<>();
            for (Object block : attachments()) {
                Position offset = ((Position) call(block, "getPosition")).relativeTo(position());
                offsets.add(new Point(offset.x, offset.y));
            }
            return Set.copyOf(offsets);
        }
    }

    /** Reflection keeps the prebuilt server out of the agent's build/runtime dependencies. */
    static Object call(Object target, String name, Object... arguments) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != arguments.length) continue;
                Class<?>[] parameters = method.getParameterTypes();
                boolean compatible = true;
                for (int i = 0; i < parameters.length; i++) {
                    if (!parameters[i].isPrimitive() && !parameters[i].isInstance(arguments[i])) compatible = false;
                }
                if (!compatible) continue;
                method.setAccessible(true);
                return method.invoke(target, arguments);
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }
}
