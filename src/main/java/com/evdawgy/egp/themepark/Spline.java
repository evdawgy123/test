package com.evdawgy.egp.themepark;

import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** A closed Catmull-Rom curve through control points, resampled at even spacing for fast lookups. */
final class Spline {
    static final double STEP = 0.25;

    private final double[] x, y, z;
    final double length;
    private final int n;

    private Spline(double[] x, double[] y, double[] z, double length) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.n = x.length;
        this.length = length;
    }

    static Spline closed(List<Vector> pts) {
        int count = pts.size();
        List<Vector> dense = new ArrayList<>();
        int sub = 24;
        for (int i = 0; i < count; i++) {
            Vector p0 = pts.get((i - 1 + count) % count), p1 = pts.get(i);
            Vector p2 = pts.get((i + 1) % count), p3 = pts.get((i + 2) % count);
            for (int k = 0; k < sub; k++) dense.add(catmull(p0, p1, p2, p3, k / (double) sub));
        }
        dense.add(dense.get(0).clone());

        double[] cum = new double[dense.size()];
        for (int i = 1; i < dense.size(); i++) cum[i] = cum[i - 1] + dense.get(i).distance(dense.get(i - 1));
        double total = cum[cum.length - 1];

        int samples = Math.max(2, (int) Math.ceil(total / STEP));
        double[] xs = new double[samples], ys = new double[samples], zs = new double[samples];
        int j = 0;
        for (int i = 0; i < samples; i++) {
            double d = i * total / samples;
            while (j < cum.length - 2 && cum[j + 1] < d) j++;
            double seg = cum[j + 1] - cum[j];
            double t = seg <= 0 ? 0 : (d - cum[j]) / seg;
            Vector a = dense.get(j), b = dense.get(j + 1);
            xs[i] = a.getX() + (b.getX() - a.getX()) * t;
            ys[i] = a.getY() + (b.getY() - a.getY()) * t;
            zs[i] = a.getZ() + (b.getZ() - a.getZ()) * t;
        }
        return new Spline(xs, ys, zs, total);
    }

    private static Vector catmull(Vector p0, Vector p1, Vector p2, Vector p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return new Vector(
                0.5 * (2 * p1.getX() + (-p0.getX() + p2.getX()) * t + (2 * p0.getX() - 5 * p1.getX() + 4 * p2.getX() - p3.getX()) * t2 + (-p0.getX() + 3 * p1.getX() - 3 * p2.getX() + p3.getX()) * t3),
                0.5 * (2 * p1.getY() + (-p0.getY() + p2.getY()) * t + (2 * p0.getY() - 5 * p1.getY() + 4 * p2.getY() - p3.getY()) * t2 + (-p0.getY() + 3 * p1.getY() - 3 * p2.getY() + p3.getY()) * t3),
                0.5 * (2 * p1.getZ() + (-p0.getZ() + p2.getZ()) * t + (2 * p0.getZ() - 5 * p1.getZ() + 4 * p2.getZ() - p3.getZ()) * t2 + (-p0.getZ() + 3 * p1.getZ() - 3 * p2.getZ() + p3.getZ()) * t3));
    }

    private double wrap(double s) {
        s %= length;
        return s < 0 ? s + length : s;
    }

    Vector pos(double s) {
        double f = wrap(s) / length * n;
        int i = (int) Math.floor(f) % n;
        int k = (i + 1) % n;
        double t = f - Math.floor(f);
        return new Vector(x[i] + (x[k] - x[i]) * t, y[i] + (y[k] - y[i]) * t, z[i] + (z[k] - z[i]) * t);
    }

    Vector tangent(double s) {
        Vector a = pos(s - 0.3), b = pos(s + 0.3);
        Vector d = b.subtract(a);
        return d.lengthSquared() < 1e-9 ? new Vector(0, 0, 1) : d.normalize();
    }

    /** dy/ds: how steep the track is here (positive = climbing). */
    double slope(double s) {
        return tangent(s).getY();
    }

    double maxHeightBetween(double from, double to) {
        double m = -Double.MAX_VALUE;
        for (double s = from; s <= to; s += 1) m = Math.max(m, pos(s).getY());
        return m;
    }
}
