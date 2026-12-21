package com.xiaofang404.mod00002.dice;

import com.mojang.math.Transformation;
import com.xiaofang404.mod00002.Mod00002;
import com.xiaofang404.mod00002.mixin.DisplayAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Vanilla display tracking replicates the server's actual pose to all observers. */
final class ThrownDie extends Display.ItemDisplay {
    private final DieBody body;
    private final ServerLevel world;
    private boolean settled;

    ThrownDie(ServerPlayer player, double side) {
        super(EntityTypes.ITEM_DISPLAY, player.level());
        world = player.level();
        var random = world.getRandom();
        Vec3 look = player.getLookAngle();
        Vec3 right = new Vec3(-look.z,0,look.x).normalize();
        if (right.length() < .1) right = CubeContact.X;
        Vec3 origin = player.getEyePosition().add(0,-.16,0).add(right.scale(side));
        Vec3 velocity = look.scale(.36+random.nextDouble()*.09).add(0,.12,0).add(right.scale(side*.14));
        Vec3 spin = new Vec3(random.nextDouble()-.5,random.nextDouble()-.5,random.nextDouble()-.5)
                .normalize().scale(.55+random.nextDouble()*.6);
        body = new DieBody(origin,velocity,spin);
        getSlot(0).set(new ItemStack(Mod00002.DIE.get()));
        DisplayAccess display = (DisplayAccess)(Object)this;
        display.diceDuration(1);
        display.diceTravel(1);
        syncPose();
        world.addFreshEntity(this);
    }

    @Override public boolean shouldBeSaved() { return false; }

    private void syncPose() {
        setPos(body.center);
        DisplayAccess display = (DisplayAccess)(Object)this;
        // ItemDisplayRenderer applies a half-turn around Y after this transform.
        var orientation = new Quaternionf(body.rotation).rotateY((float)Math.PI);
        display.diceTransform(new Transformation(null,orientation,new Vector3f((float)(2*DieBody.HALF)),null));
        display.diceDelay(0);
    }

    boolean advance(DiceGame.Chunk chunk, ThrownDie other) {
        if (!settled) {
            settled = body.tick(world,chunk,other==null ? null : other.body);
            syncPose();
            if (body.impact > .13) world.playSound(null,getX(),getY(),getZ(),
                    SoundEvents.BAMBOO_WOOD_BUTTON_CLICK_ON,SoundSource.PLAYERS,
                    (float)Math.min(.75,body.impact),1.25f);
        }
        return settled;
    }

    int face() { return body.face(); }
}
