package com.xiaofang404.danmakuportal;

import java.util.Arrays;

/** 仅用于本地预览。每轮 24 个昵称，六种像素动物各有四套配色。 */
final class PreviewProfiles {
    private static final String[] NAMES = {
            "橘子", "小青蛙", "桃桃", "栗子熊", "云海", "狐狸尾巴",
            "薄荷糖", "椰子冻", "小雪团", "阿布", "蓝莓冰", "落日",
            "年糕", "荷叶尖", "星星糖", "麦芽", "南极来信", "柚子",
            "墨鱼丸", "青柠", "月亮船", "可可", "小浪花", "枫叶"
    };
    static final int COUNT = NAMES.length;
    private static final int[] COLORS = {
            0xffffa34d, 0xff79d683, 0xffff9dbf, 0xffc88d5c, 0xff77b5ef, 0xffef7350,
            0xff72dcd0, 0xffe2c686, 0xffabd5f5, 0xffa994ed, 0xff8a8bea, 0xffed97ac,
            0xffefc477, 0xff58c1ac, 0xffd198fa, 0xfff4ac53, 0xff72d6de, 0xffffb638,
            0xff9ca3cc, 0xffb4de53, 0xfff4bc82, 0xffac7869, 0xff748ddc, 0xffdb604a
    };
    private static final String[] TEXT = {
            "主播看这里！", "我也来啦", "好可爱！", "今天去哪里冒险？", "一起去看日落吧", "后面有只鸡！",
            "找到钻石了吗？", "给小屋种点花吧", "前排围观", "我在天上飞！", "记得带火把", "出发！"
    };

    static Danmaku message(long sequence, int index) {
        // 外部 ID 不允许控制字符，预览不会和直播间用户合并。
        return new Danmaku("\u0000preview-" + sequence, NAMES[index], "", TEXT[index % TEXT.length]);
    }

    static int color(int index) {
        return COLORS[index];
    }

    static int[] pixels(int index, int fur) {
        int[] p = new int[16 * 16];
        int ink = 0xff382d43, cream = 0xfffff5de, blush = 0xffff9399;
        int kind = index % 6;
        Arrays.fill(p, new int[]{0xffffebca, 0xffd5f6ff, 0xffffe1ed, 0xffe3defc}[index / 6]);
        // 两侧对称的耳朵、眼眶和头部轮廓。
        for (int x : new int[]{2, 10}) {
            switch (kind) {
                case 0, 5 -> {
                    fill(p, x, 2, 4, 5, fur);
                    fill(p, x == 2 ? 2 : 12, 1, 2, 2, fur);
                    fill(p, x + 1, 3, 2, 2, blush);
                }
                case 1 -> fill(p, x - 1, 3, 6, 5, fur);
                case 2 -> {
                    fill(p, x + 1, 0, 3, 7, fur);
                    fill(p, x + 2, 1, 1, 4, blush);
                }
                case 3 -> {
                    fill(p, x - 1, 2, 5, 5, fur);
                    fill(p, x, 3, 3, 3, ink);
                }
                case 4 -> fill(p, 5, 2, 6, 4, fur);
            }
        }
        fill(p, 3, 5, 10, 10, fur);
        fill(p, 1, 7, 14, 6, fur);
        fill(p, 5, 14, 6, 2, fur);
        if (kind == 0) {
            for (int x = 5; x <= 9; x += 2) fill(p, x, 5, 1, 2, ink);
        } else if (kind == 3) {
            fill(p, 5, 10, 6, 4, cream);
        } else if (kind == 4 || kind == 5) {
            fill(p, 3, kind == 4 ? 7 : 11, 10, kind == 4 ? 7 : 3, cream);
            fill(p, 5, 13, 6, 2, cream);
        }
        for (int x : new int[]{4, 10}) {
            int y = kind == 1 ? 4 : 8;
            if (kind == 1) fill(p, x - 1, y, 4, 4, cream);
            fill(p, x, y + 1, 2, 2, ink);
            fill(p, x, y + 1, 1, 1, -1);
            fill(p, x == 4 ? 2 : 12, kind == 1 ? 9 : 11, 2, 1, blush);
        }
        if (kind == 1) {
            fill(p, 5, 10, 6, 1, ink);
            fill(p, 4, 9, 1, 1, ink);
            fill(p, 11, 9, 1, 1, ink);
        } else if (kind == 4) {
            fill(p, 6, 11, 4, 1, 0xffff952f);
            fill(p, 7, 12, 2, 1, 0xffef7132);
        } else {
            fill(p, 7, 11, 2, 1, kind == 2 ? blush : ink);
            fill(p, 6, 12, 1, 1, ink);
            fill(p, 9, 12, 1, 1, ink);
        }
        return p;
    }

    private static void fill(int[] pixels, int x, int y, int w, int h, int color) {
        for (int row = y; row < y + h; row++) {
            Arrays.fill(pixels, row * 16 + x, row * 16 + x + w, color);
        }
    }
}
