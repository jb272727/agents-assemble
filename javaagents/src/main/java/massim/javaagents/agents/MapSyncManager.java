
package massim.javaagents.agents;

import massim.javaagents.agents.LocalMap.Point;

public class MapSyncManager {

    /**
     * Calculates the coordinate offset needed to translate
     * another agent's local coordinates into our shared
     * coordinate system.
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
     * Converts a local coordinate into shared coordinates.
     */
    public static Point toShared(Point local, Point offset) {
        return local.add(offset);
    }

    /**
     * Converts a shared coordinate into local coordinates.
     */
    public static Point toLocal(Point shared, Point offset) {
        return shared.subtract(offset);
    }
}
