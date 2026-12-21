package com.xiaofang404.mod00002.dice;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Separating-axis contacts between two dice or a die and a block collision box. */
record CubeContact(Vec3 normal, double depth) {
    static final Vec3 X = new Vec3(1,0,0), Y = new Vec3(0,1,0), Z = new Vec3(0,0,1);
    private static final Vec3[] WORLD = {X,Y,Z};

    static CubeContact find(Vec3 center, Vec3[] axes, AABB block) {
        Vec3 delta = center.subtract(block.getCenter());
        Vec3 half = new Vec3(block.getXsize(), block.getYsize(), block.getZsize()).scale(.5);
        return find(delta,axes,WORLD,half);
    }

    static CubeContact between(Vec3 delta, Vec3[] first, Vec3[] second) {
        double h = DieBody.HALF;
        return find(delta,first,second,new Vec3(h,h,h));
    }

    private static CubeContact find(Vec3 delta, Vec3[] axes, Vec3[] other, Vec3 half) {
        Vec3[] tests = new Vec3[15];
        int i = 0;
        for (Vec3 axis : other) {
            tests[i++] = axis;
            for (Vec3 local : axes) tests[i++] = axis.cross(local);
        }
        for (Vec3 local : axes) tests[i++] = local;

        double minimum = Double.POSITIVE_INFINITY;
        Vec3 normal = Y;
        for (Vec3 test : tests) {
            double length = test.length();
            if (length < 1e-6) continue;
            Vec3 axis = test.scale(1/length);
            double radius = Math.abs(axis.dot(other[0]))*half.x + Math.abs(axis.dot(other[1]))*half.y
                    + Math.abs(axis.dot(other[2]))*half.z;
            double distance = delta.dot(axis);
            double overlap = radius + extent(axes, axis) - Math.abs(distance);
            if (overlap <= 0) return null;
            if (overlap < minimum) {
                minimum = overlap;
                normal = distance < 0 ? axis.scale(-1) : axis;
            }
        }
        return new CubeContact(normal, minimum);
    }

    static double extent(Vec3[] axes, Vec3 normal) {
        double sum = 0;
        for (Vec3 axis : axes) sum += Math.abs(axis.dot(normal));
        return sum * DieBody.HALF;
    }

    // Radius to the contacting corner, or the middle of a contacting edge/face.
    Vec3 arm(Vec3[] axes) {
        Vec3 arm = Vec3.ZERO;
        for (Vec3 axis : axes) {
            double dot = axis.dot(normal);
            if (Math.abs(dot) > .015) arm = arm.add(axis.scale(-Math.copySign(DieBody.HALF, dot)));
        }
        return arm;
    }
}
