package com.xiaofang404.danmakuportal;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

final class SpiritRenderer {
    private static final int LIGHT = LightCoordsUtil.FULL_BRIGHT;
    private static final int INK = 0xff37283a;
    private static final int PAPER = 0xfffff2d8;
    private static final float HALF = .225f;

    static void submit(SubmitCustomGeometryEvent event) {
        var state = event.getLevelRenderState();
        var frames = state.getRenderData(Spirits.FRAMES);
        if (frames == null || frames.isEmpty()) return;
        var camera = state.cameraRenderState;
        var nodes = event.getSubmitNodeCollector();
        var pose = event.getPoseStack();
        for (Spirits.Frame f : frames) {
            pose.pushPose();
            pose.translate(f.position().subtract(camera.pos));
            pose.scale(f.scale(), f.scale(), f.scale());
            pose.pushPose();
            pose.rotate(Axis.YP, f.yaw() + .06f * (float) Math.sin(f.phase() * .2));
            pose.pushPose();
            pose.rotate(Axis.XP, f.pitch() + .035f * (float) Math.cos(f.phase() * .3));
            pose.rotate(Axis.ZP, .035f * (float) Math.sin(f.phase() * .35)
                    + .09f * f.reaction() * (float) Math.cos(f.phase() * .35));
            cube(nodes, pose, f);
            wings(nodes, pose, f);
            pose.popPose();
            sparks(nodes, pose, f);
            pose.popPose();
            pose.rotate(camera.orientation);
            label(nodes, pose, f);
            pose.popPose();
        }
    }

    private static int mix(int a, int b, int weight) {
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int x = (a >>> shift) & 255;
            int y = (b >>> shift) & 255;
            result |= ((x * (100 - weight) + y * weight) / 100) << shift;
        }
        return result;
    }

    private static void cube(SubmitNodeCollector nodes, PoseStack pose, Spirits.Frame f) {
        int color = f.face().color();
        int rim = mix(color, 0xffffffff, 50);
        int shadow = mix(color, INK, 40);
        var solid = RenderTypes.entityCutout(Avatars.WHITE, false);
        for (int i = 0; i < 6; i++) {
            pose.pushPose();
            if (i < 4) pose.rotateDegrees(Axis.YP, 90 * i);
            else pose.rotateDegrees(Axis.XP, i == 4 ? -90 : 90);
            pose.translate(0, 0, HALF);
            int side = i;
            nodes.submitCustomGeometry(pose, solid, (p, v) -> {
                rect(p, v, -HALF, -HALF, HALF, HALF, 0, side == 4 ? rim : side == 5 ? shadow : color);
                rect(p, v, -HALF, .207f, HALF, HALF, .001f, rim);
                rect(p, v, -HALF, -HALF, HALF, -.207f, .001f, shadow);
                if (side == 0) {
                    rect(p, v, -.205f, -.205f, .205f, .205f, .001f, mix(color, INK, 70));
                    rect(p, v, -.212f, -.207f, -.198f, .207f, .002f, rim);
                    rect(p, v, .198f, -.207f, .212f, .207f, .002f, shadow);
                    rect(p, v, -.19f, .209f, -.102f, .223f, .003f, 0xffffffff);
                    if (f.face().texture().equals(Avatars.WHITE)) {
                        rect(p, v, -.195f, -.195f, .195f, .195f, .003f, PAPER);
                        boolean blink = f.phase() % 22 < .85f && f.reaction() == 0;
                        for (int sign = -1; sign <= 1; sign += 2) {
                            float x = .085f * sign;
                            rect(p, v, x - .022f, .01f, x + .022f, blink ? .022f : .08f, .005f, INK);
                            if (!blink) rect(p, v, x - .015f, .05f, x + .002f, .07f, .007f, -1);
                            rect(p, v, x - .036f, -.049f, x + .036f, -.025f, .005f, 0xffffaaa5);
                        }
                        float mouth = -.079f - .038f * f.reaction();
                        rect(p, v, -.037f, mouth, .037f, -.056f, .005f, INK);
                        rect(p, v, -.023f, mouth, .023f, mouth + .012f, .007f, 0xffff8293);
                    }
                } else {
                    rect(p, v, -.027f, -.105f, .027f, .105f, .002f, shadow);
                    rect(p, v, -.046f, -.046f, .046f, .046f, .004f, PAPER);
                    rect(p, v, -.016f, -.092f, .016f, .092f, .006f, -1);
                    rect(p, v, -.08f, -.016f, .08f, .016f, .008f, -1);
                    rect(p, v, -.19f, .16f, -.095f, .187f, .002f, PAPER);
                }
            });
            if (side == 0 && !f.face().texture().equals(Avatars.WHITE)) {
                nodes.submitCustomGeometry(pose, RenderTypes.entityCutout(f.face().texture(), false),
                        (p, v) -> rect(p, v, -.195f, -.195f, .195f, .195f, .004f, 0xffffffff));
            }
            pose.popPose();
        }
    }

    private static void wings(SubmitNodeCollector nodes, PoseStack pose, Spirits.Frame f) {
        float beat = f.phase() * 1.55f;
        int tint = mix(f.face().color(), 0xffffffff, 72);
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            pose.translate(side * HALF, .015f, 0);
            pose.rotate(Axis.YP, side * (.22f + .50f * (float) Math.sin(beat)));
            pose.rotate(Axis.ZP, side * (.26f * f.reaction() + .19f * (float) Math.cos(beat)));
            float span = .32f + .045f * f.reaction();
            float tip = side * span;
            nodes.submitCustomGeometry(pose, RenderTypes.entityTranslucent(Avatars.WING, false),
                    (p, v) -> rect(p, v, 0, -span * .36f, tip, span * .64f, 0, tint));
            pose.popPose();
        }
    }

    private static void sparks(SubmitNodeCollector nodes, PoseStack pose, Spirits.Frame f) {
        nodes.submitCustomGeometry(pose, RenderTypes.entityTranslucent(Avatars.WHITE, false), (p, v) -> {
            for (int i = 0; i < 4; i++) {
                float fall = (f.phase() * .13f + i * .25f) % 1;
                float x = (.09f + .12f * fall) * (float) Math.sin(i * 1.8 + f.phase() * .15);
                float y = -.26f - .39f * fall;
                float r = .025f * (1 - fall);
                int tint = ((int) (235 * (1 - fall)) << 24) | (mix(f.face().color(), PAPER, 28) & 0xffffff);
                rect(p, v, x - r, y - r, x + r, y + r, 0, tint);
            }
            if (f.reaction() > 0) {
                float pulse = (float) Math.sin(f.reaction() * Math.PI);
                for (int sign = -1; sign <= 1; sign += 2) {
                    float x = sign * (.51f - .23f * f.reaction());
                    float y = .29f - .2f * f.reaction() + sign * .045f;
                    float r = .05f * pulse;
                    rect(p, v, x - r, y - r / 5, x + r, y + r / 5, 0, PAPER);
                    rect(p, v, x - r / 5, y - r * 1.35f, x + r / 5, y + r * 1.35f, .001f, -1);
                }
            }
        });
    }

    private static void label(SubmitNodeCollector nodes, PoseStack pose, Spirits.Frame f) {
        pose.translate(0, .44f, 0);
        pose.scale(.0115f, -.0115f, .0115f);
        float nameX = -f.nameWidth() / 2f;
        panel(nodes, pose, nameX - 4, -2, -nameX + 4, 10, 0xd51e1a2c);
        panel(nodes, pose, nameX - 3, 10, -nameX + 3, 11, f.face().color());
        pose.translate(0, 0, .2f);
        nodes.submitText(pose, nameX, 0, f.name(), false, Font.DisplayMode.NORMAL, LIGHT, -1, 0, 0);
        if (f.lines().isEmpty()) return;
        float left = -f.width() / 2f;
        float top = -13 - 11 * f.lines().size();
        bubble(nodes, pose, left - 6, top - 5, -left + 6, -10, INK);
        panel(nodes, pose, -4, -10, 4, -7, INK);
        panel(nodes, pose, -2, -7, 2, -5, INK);
        pose.translate(0, 0, .2f);
        bubble(nodes, pose, left - 5, top - 4, -left + 5, -11, PAPER);
        panel(nodes, pose, -3, -11, 3, -8, PAPER);
        panel(nodes, pose, -1, -8, 1, -6, PAPER);
        pose.translate(0, 0, .2f);
        for (int i = 0; i < f.lines().size(); i++) {
            Spirits.Line line = f.lines().get(i);
            nodes.submitText(pose, -line.width() / 2f, top + i * 11, line.text(), false, Font.DisplayMode.NORMAL,
                    LIGHT, INK, 0, 0);
        }
    }

    private static void bubble(SubmitNodeCollector nodes, PoseStack pose, float x0, float y0,
                               float x1, float y1, int color) {
        panel(nodes, pose, x0 + 2, y0, x1 - 2, y0 + 2, color);
        panel(nodes, pose, x0, y0 + 2, x1, y1 - 2, color);
        panel(nodes, pose, x0 + 2, y1 - 2, x1 - 2, y1, color);
    }

    private static void panel(SubmitNodeCollector nodes, PoseStack pose, float x0, float y0,
                              float x1, float y1, int color) {
        nodes.submitTextBackground(pose, x0, y0, x1, y1, color, Font.DisplayMode.NORMAL, LIGHT);
    }

    private static void rect(PoseStack.Pose p, VertexConsumer v, float x0, float y0, float x1, float y1,
                             float z, int color) {
        // 左翼只翻转纹理坐标，保持两个面朝向一致。
        float left = Math.min(x0, x1), right = Math.max(x0, x1);
        float u = x0 > x1 ? 1 : 0;
        vertex(p, v, left, y0, z, color, u, 1);
        vertex(p, v, right, y0, z, color, 1 - u, 1);
        vertex(p, v, right, y1, z, color, 1 - u, 0);
        vertex(p, v, left, y1, z, color, u, 0);
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer v, float x, float y, float z,
                               int color, float u, float t) {
        v.addVertex(p, x, y, z).setColor(color).setUv(u, t).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LIGHT).setNormal(p, 0, 0, 1);
    }
}
