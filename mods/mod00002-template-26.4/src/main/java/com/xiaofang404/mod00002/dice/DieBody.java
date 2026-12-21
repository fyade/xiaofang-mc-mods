package com.xiaofang404.mod00002.dice;

import java.util.ArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static com.xiaofang404.mod00002.dice.CubeContact.*;

/** Server-side rigid body. Units are blocks, ticks and radians. */
final class DieBody {
    static final double HALF = .19;
    private static final int STEPS = 8;
    private static final double INVERSE_INERTIA = 1.5 / (HALF*HALF);
    final Quaternionf rotation = new Quaternionf();
    Vec3 center;
    private Vec3 velocity, spin;
    private int quiet;
    private boolean grounded;
    double impact;

    DieBody(Vec3 center, Vec3 velocity, Vec3 spin) {
        this.center = center;
        this.velocity = velocity;
        this.spin = spin;
    }

    private Vec3[] axes() {
        return new Vec3[]{rotate(1,0,0), rotate(0,1,0), rotate(0,0,1)};
    }

    private Vec3 rotate(float x, float y, float z) {
        var v = rotation.transform(new Vector3f(x,y,z));
        return new Vec3(v.x,v.y,v.z);
    }

    boolean tick(ServerLevel level, DiceGame.Chunk chunk, DieBody other) {
        impact = 0;
        var boxes = new ArrayList<AABB>();
        var area = new AABB(center, center).inflate(1.5);
        for (var shape : level.getBlockCollisions(null, area)) boxes.addAll(shape.toAabbs());
        int x = chunk.x()*16, z = chunk.z()*16;
        Vec3[] otherAxes = other==null ? null : other.axes();
        for (int i=0; i<STEPS; i++) {
            grounded = false;
            velocity = velocity.add(0,-.047/STEPS,0);
            center = center.add(velocity.scale(1.0/STEPS));
            double speed = spin.length();
            if (speed > 1e-6) rotation.premul(new Quaternionf().rotationAxis((float)(speed/STEPS),
                    (float)(spin.x/speed),(float)(spin.y/speed),(float)(spin.z/speed))).normalize();
            Vec3[] axes = axes();
            if (other!=null && center.distanceToSqr(other.center)<.45) {
                var hit = CubeContact.between(center.subtract(other.center),axes,otherAxes);
                if (hit!=null) resolvePair(axes,hit,other);
            }
            for (AABB box : boxes) {
                var hit = CubeContact.find(center, axes, box);
                if (hit != null) resolve(axes, hit);
            }
            double rx = extent(axes,X), rz = extent(axes,Z);
            wall(axes,X,x+rx-center.x);
            wall(axes,X.scale(-1),center.x+rx-x-16);
            wall(axes,Z,z+rz-center.z);
            wall(axes,Z.scale(-1),center.z+rz-z-16);
            if (grounded) {
                velocity = velocity.multiply(.96, .89, .96);
                spin = spin.scale(.91);
            }
        }
        velocity = velocity.scale(.986);
        spin = spin.scale(.99);
        if (!grounded || velocity.length() > .04 || spin.length() > .18) {
            quiet = 0;
            return false;
        }
        // Resolve resting contact without letting numerical jitter rock the die forever.
        Vec3 up = topNormal();
        Quaternionf correction = new Quaternionf().rotationTo((float)up.x,(float)up.y,(float)up.z,0,1,0);
        double oldHeight = extent(axes(),Y);
        rotation.slerp(correction.mul(rotation), ++quiet >= 5 ? 1f : .42f).normalize();
        center = center.add(0,extent(axes(),Y)-oldHeight,0);
        return quiet >= 5;
    }

    private void resolvePair(Vec3[] axes, CubeContact hit, DieBody other) {
        if (other.quiet>=5) {
            resolve(axes,hit);
            return;
        }
        Vec3 n = hit.normal();
        Vec3 correction = n.scale(hit.depth()/2);
        center = center.add(correction);
        other.center = other.center.subtract(correction);
        Vec3 arm = hit.arm(axes);
        Vec3 opposite = hit.arm(other.axes()).scale(-1);
        Vec3 relative = velocity.add(spin.cross(arm))
                .subtract(other.velocity.add(other.spin.cross(opposite)));
        double approach = -relative.dot(n);
        if (approach <= 0) return;
        double denominator = effectiveMassDenominator(arm,n) + effectiveMassDenominator(opposite,n);
        Vec3 impulse = n.scale(1.4*approach/denominator);
        velocity = velocity.add(impulse);
        other.velocity = other.velocity.subtract(impulse);
        spin = spin.add(arm.cross(impulse).scale(INVERSE_INERTIA));
        other.spin = other.spin.subtract(opposite.cross(impulse).scale(INVERSE_INERTIA));
    }

    private void wall(Vec3[] axes, Vec3 normal, double depth) {
        if (depth > 0) resolve(axes,new CubeContact(normal,depth));
    }

    private void resolve(Vec3[] axes, CubeContact hit) {
        Vec3 n = hit.normal();
        center = center.add(n.scale(hit.depth()));
        grounded |= n.y > .85;
        Vec3 arm = hit.arm(axes);
        Vec3 contact = velocity.add(spin.cross(arm));
        double incoming = -contact.dot(n);
        if (incoming <= 0) return;
        impact = Math.max(impact,incoming);
        double bounce = incoming > .08 ? .48 : 0;
        double impulse = incoming*(1+bounce) / effectiveMassDenominator(arm,n);
        Vec3 force = n.scale(impulse);
        Vec3 slip = contact.add(n.scale(incoming));
        if (slip.length() > 1e-6) {
            Vec3 tangent = slip.normalize();
            double friction = Math.min(.42*impulse,slip.length()/effectiveMassDenominator(arm,tangent));
            force = force.subtract(tangent.scale(friction));
        }
        velocity = velocity.add(force);
        spin = spin.add(arm.cross(force).scale(INVERSE_INERTIA));
    }

    private double effectiveMassDenominator(Vec3 arm, Vec3 direction) {
        Vec3 torque = arm.cross(direction);
        return 1 + INVERSE_INERTIA*torque.dot(torque);
    }

    // Model faces: +Y=1, +X=2, +Z=3. Opposite faces sum to seven.
    private Vec3 topNormal() {
        Vec3[] a = axes();
        Vec3 top = a[1];
        for (Vec3 axis : a) if (Math.abs(axis.y)>Math.abs(top.y)) top=axis;
        return top.y<0 ? top.scale(-1) : top;
    }

    int face() {
        Vec3[] a = axes();
        if (Math.abs(a[1].y) > .9) return a[1].y>0 ? 1 : 6;
        if (Math.abs(a[0].y) > .9) return a[0].y>0 ? 2 : 5;
        return a[2].y>0 ? 3 : 4;
    }
}
