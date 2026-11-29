package com.evdawgy.egp.themepark;

import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * A closed Catmull-Rom curve through control points, resampled at even spacing for fast lookups.
 * Also keeps a twist-free "up" direction along the track so loops and corkscrews turn cars upside down properly.
 */
final class Spline {
    static final double STEP = 0.25;

    private final double[] x, y, z;
    private final double[] ux, uy, uz;
    final double length;
    private final int n;
    /** distance along the track of each control point */
    final double[] knots;

    private Spline(double[] x, double[] y, double[] z, double length, double[] knots) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.n = x.length;
        this.length = length;
        this.knots = knots;
        ux = new double[n];
        uy = new double[n];
        uz = new double[n];
        frames();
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
        double[] knots = new double[count];
        for (int i = 0; i < count; i++) knots[i] = cum[i * sub];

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
        return new Spline(xs, ys, zs, total, knots);
    }

    private static Vector catmull(Vector p0, Vector p1, Vector p2, Vector p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return new Vector(
                0.5 * (2 * p1.getX() + (-p0.getX() + p2.getX()) * t + (2 * p0.getX() - 5 * p1.getX() + 4 * p2.getX() - p3.getX()) * t2 + (-p0.getX() + 3 * p1.getX() - 3 * p2.getX() + p3.getX()) * t3),
                0.5 * (2 * p1.getY() + (-p0.getY() + p2.getY()) * t + (2 * p0.getY() - 5 * p1.getY() + 4 * p2.getY() - p3.getY()) * t2 + (-p0.getY() + 3 * p1.getY() - 3 * p2.getY() + p3.getY()) * t3),
                0.5 * (2 * p1.getZ() + (-p0.getZ() + p2.getZ()) * t + (2 * p0.getZ() - 5 * p1.getZ() + 4 * p2.getZ() - p3.getZ()) * t2 + (-p0.getZ() + 3 * p1.getZ() - 3 * p2.getZ() + p3.getZ()) * t3));
    }

    private Vector sample(int i) {
        i = Math.floorMod(i, n);
        return new Vector(x[i], y[i], z[i]);
    }

    private Vector sampleTangent(int i) {
        Vector d = sample(i + 1).subtract(sample(i - 1));
        return d.lengthSquared() < 1e-12 ? new Vector(0, 0, 1) : d.normalize();
    }

    /** Rotation-minimising frame (double reflection), with the leftover twist spread round the loop. */
    private void frames() {
        Vector t0 = sampleTangent(0);
        Vector u = new Vector(0, 1, 0);
        if (Math.abs(t0.dot(u)) > 0.95) u = new Vector(1, 0, 0);
        u = u.subtract(t0.clone().multiply(u.dot(t0))).normalize();
        Vector[] ups = new Vector[n + 1];
        Vector[] ts = new Vector[n + 1];
        ups[0] = u;
        ts[0] = t0;
        for (int i = 0; i < n; i++) {
            Vector xi = sample(i), xn = sample(i + 1);
            Vector ti = ts[i], tn = sampleTangent(i + 1);
            Vector v1 = xn.clone().subtract(xi);
            double c1 = v1.dot(v1);
            Vector r = ups[i];
            if (c1 > 1e-12) {
                Vector rL = r.clone().subtract(v1.clone().multiply(2 / c1 * v1.dot(r)));
                Vector tL = ti.clone().subtract(v1.clone().multiply(2 / c1 * v1.dot(ti)));
                Vector v2 = tn.clone().subtract(tL);
                double c2 = v2.dot(v2);
                r = c2 > 1e-12 ? rL.subtract(v2.clone().multiply(2 / c2 * v2.dot(rL))) : rL;
            }
            ups[i + 1] = r.normalize();
            ts[i + 1] = tn;
        }
        // twist left over after going all the way round
        Vector a = ups[0], b = ups[n];
        double twist = Math.atan2(a.clone().crossProduct(b).dot(t0), a.dot(b));
        for (int i = 0; i < n; i++) {
            double ang = -twist * i / n;
            Vector up = rotate(ups[i], ts[i], ang);
            ux[i] = up.getX();
            uy[i] = up.getY();
            uz[i] = up.getZ();
        }
    }

    private static Vector rotate(Vector v, Vector axis, double ang) {
        double c = Math.cos(ang), s = Math.sin(ang);
        Vector k = axis.clone().normalize();
        return v.clone().multiply(c).add(k.clone().crossProduct(v).multiply(s)).add(k.multiply(k.dot(v) * (1 - c)));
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

    /** Which way is "up" for a car at this point (points down at the top of a loop). */
    Vector up(double s) {
        int i = (int) Math.round(wrap(s) / length * n) % n;
        Vector u = new Vector(ux[i], uy[i], uz[i]);
        Vector t = tangent(s);
        u.subtract(t.clone().multiply(u.dot(t)));
        return u.lengthSquared() < 1e-9 ? new Vector(0, 1, 0) : u.normalize();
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
