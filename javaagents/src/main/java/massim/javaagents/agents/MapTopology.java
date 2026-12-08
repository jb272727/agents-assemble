package massim.javaagents.agents;

import static massim.javaagents.agents.LocalMap.Point;

/** Proven axis periods of the rectangular torus; zero means unknown. */
record MapTopology(int xPeriod, int yPeriod) {
    static final MapTopology UNKNOWN = new MapTopology(0, 0);

    MapTopology {
        if (xPeriod < 0 || yPeriod < 0) throw new IllegalArgumentException("Negative map period");
    }

    MapTopology withLoop(Point residual) {
        return new MapTopology(gcd(xPeriod, Math.abs(residual.x())), gcd(yPeriod, Math.abs(residual.y())));
    }

    MapTopology combine(MapTopology other) {
        return new MapTopology(gcd(xPeriod, other.xPeriod), gcd(yPeriod, other.yPeriod));
    }

    Point key(Point p) {
        return new Point(xPeriod == 0 ? p.x() : Math.floorMod(p.x(), xPeriod),
                yPeriod == 0 ? p.y() : Math.floorMod(p.y(), yPeriod));
    }

    Point relative(Point from, Point to) {
        return new Point(delta(to.x() - from.x(), xPeriod), delta(to.y() - from.y(), yPeriod));
    }

    Point near(Point p, Point reference) { return reference.add(relative(reference, p)); }
    int distance(Point a, Point b) { return relative(a, b).distance(Point.ZERO); }

    private static int delta(int value, int period) {
        if (period == 0) return value;
        int positive = Math.floorMod(value, period);
        return positive <= period / 2 ? positive : positive - period;
    }

    private static int gcd(int a, int b) {
        while (b != 0) { int remainder = a % b; a = b; b = remainder; }
        return a;
    }
}
