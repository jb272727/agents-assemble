package massim.javaagents.agents;

import static massim.javaagents.agents.LocalMap.Point;

/** Numerical frame checks, independent of any future discovery or map-team protocol. */
public final class MapSyncManagerTest {
    public static void main(String[] args) {
        encounterInAnAlreadyAlignedFrame();
        reciprocalFramesAndMovement();
        translationThroughThreeFrames();
        localSharedRoundTrips();
        System.out.println("Map coordinate translation checks passed (discovery and team merging are not implemented).");
    }

    private static void encounterInAnAlreadyAlignedFrame() {
        Point myPosition = new Point(4, -3);
        Point relativePeer = new Point(-2, 5);
        Point peerPosition = new Point(-6, 8);
        Point myOffset = new Point(10, -7);
        Point peerOffset = MapSyncManager.calculatePeerOffset(myPosition, relativePeer, peerPosition, myOffset);
        equal(peerOffset, new Point(18, -13), "The peer offset must include our existing local-to-team offset");
        equal(MapSyncManager.toShared(peerPosition, peerOffset), new Point(12, -5),
                "Both agents must place the observed peer on the same team-frame tile");
        equal(MapSyncManager.toLocal(new Point(12, -5), myOffset), new Point(2, 2),
                "A shared point must translate into the receiving agent's private frame");
    }

    private static void reciprocalFramesAndMovement() {
        Point first = new Point(4, -3);
        Point second = new Point(-6, 8);
        Point relative = new Point(-2, 5);
        Point offset = MapSyncManager.calculatePeerOffset(first, relative, second, Point.ZERO);
        equal(offset, new Point(8, -6), "An initial encounter must align different private origins");
        equal(MapSyncManager.calculatePeerOffset(second, new Point(2, -5), first, Point.ZERO),
                new Point(-8, 6), "Reciprocal transforms must have opposite offsets");
        // First moves east and second moves north; the frame offset stays fixed.
        equal(MapSyncManager.calculatePeerOffset(new Point(5, -3), new Point(-3, 4),
                new Point(-6, 7), Point.ZERO), offset, "Confirmed movement must not change the frame transform");
    }

    private static void translationThroughThreeFrames() {
        Point secondOffset = new Point(8, -6);
        Point thirdOffset = MapSyncManager.calculatePeerOffset(new Point(-6, 8), new Point(3, -2),
                new Point(2, 4), secondOffset);
        equal(thirdOffset, new Point(3, -4), "An encounter through an aligned peer must compose offsets");
        Point thirdGoal = new Point(-3, 7);
        Point teamGoal = MapSyncManager.toShared(thirdGoal, thirdOffset);
        equal(teamGoal, new Point(0, 3), "An explored landmark must translate into the team's frame");
        equal(MapSyncManager.toLocal(teamGoal, secondOffset), new Point(-8, 9),
                "An aligned teammate must receive the landmark in its own private coordinates");
    }

    private static void localSharedRoundTrips() {
        for (Point offset : new Point[]{Point.ZERO, new Point(15, -21), new Point(-8, 13)}) {
            for (int x = -12; x <= 12; x++) {
                for (int y = -12; y <= 12; y++) {
                    Point local = new Point(x, y);
                    equal(MapSyncManager.toLocal(MapSyncManager.toShared(local, offset), offset), local,
                            "Local/shared conversion must round-trip in every quadrant");
                }
            }
        }
    }

    private static void equal(Point actual, Point expected, String message) {
        if (!expected.equals(actual)) throw new AssertionError(message + "; expected=" + expected + ", actual=" + actual);
    }
}
