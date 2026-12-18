package com.xiaofang404.mod00003.mixin;

import com.xiaofang404.mod00003.RelayAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class RelayHudMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void mod00003$rim(GuiGraphicsExtractor g, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || ((Hud)(Object)this).isHidden()) return;
        int state = RelayAccess.pose(player);
        int w = g.guiWidth(), h = g.guiHeight();
        if (state == -1 && mc.options.getCameraType().isFirstPerson()) {
            int bob = (int)(Math.sin(player.tickCount * .41) * 3);
            for (int i = 0; i < 24; i++) {
                int x = i * w / 24, next = (i + 1) * w / 24;
                int y = h - h / 6 - Math.abs(i - 12) * Math.abs(i - 12) * h / 600 + bob;
                g.fill(x, y, next, h, i % 4 == 0 ? 0xff374551 : 0xff455562);
                g.fill(x, y, next, y + 6, 0xff1c2634);
                g.fill(x, y + 1, next, y + 3, 0xffdae7e8);
                if (i % 5 == 1) g.fill(x + 2, y + 10, x + 6, y + 14, 0xff879ca8);
            }
            g.fill(0, h - 12 + bob, w, h, 0x982490ca);
        } else if (state > 0 && player.isUsingItem()) {
            int power = Math.min(100, player.getTicksUsingItem());
            int x = w / 2 - 51, y = h / 2 + 19;
            g.fill(x, y, x + 102, y + 6, 0xc013202c);
            g.fill(x + 1, y + 1, x + 1 + power, y + 5, power == 100 ? 0xffff694d : 0xff52dcff);
            for (int n : new int[]{10,20,40,60}) g.fill(x + n, y, x + n + 1, y + 6, 0xffe0faff);
        }
    }
}
