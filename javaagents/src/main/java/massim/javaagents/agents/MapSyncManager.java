package massim.javaagents.agents;

import massim.javaagents.agents.LocalMap.Point;

/**
 * Translation math for verified, aligned map frames. This utility does not discover
 * peers, establish team membership, merge map contents, or detect world dimensions.
 */
public final class MapSyncManager {

    private MapSyncManager() {}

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
