package com.xiaofang404.mod00002;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Client only. All actions still go through the server's command validation. */
@EventBusSubscriber(modid=Mod00002.MODID,value=Dist.CLIENT)
public final class DiceScreen extends Screen {
    private static boolean pressed;
    private int east, south, stride=1;
    private Button preview, depart, clear, strideButton;
    private enum Page { ROUTE, MORE, GUIDE }
    private Page page = Page.ROUTE;
    private Page previous = Page.ROUTE;
    private int chapter;
    private int left, top;

    private record Chapter(String title, String... lines) {}
    private static final int GOLD = 0xFFFFCE65;
    private static final Chapter[] GUIDE = {
        new Chapter("第一次移动",
            "你只能在边界内活动。投骰子可以换区块。",
            "收集资源、进入末地，最终击败末影龙。",
            "§e1  手持骰子右键，或在首页点「投掷 / 接手」。",
            "§e2  等骰子停下，看屏幕下方的点数。",
            "§e3  按 G 选方向。例如投出 3 点，步长选 1，",
            "    点两次「东」、一次「北」，共走 3 个区块。",
            "§e4  点「确认出发」，看屏幕中央的 3 秒倒计时。",
            "倒计时结束后传送。按 G 可取消出发，保留点数。"),
        new Chapter("规划路线",
            "§e普通移动  ·  1 点走 1 个区块（16 格）",
            "东西和南北距离相加，不能超过本轮点数。",
            "可以少走，移动后剩余点数不会留到下一轮。",
            "§e步长  ·  每点一次方向增加 1、5 或 10 个区块",
            "点反方向可以往回调，点「清空」重新规划。",
            "§e检测落点  ·  只预览，不出发",
            "查看聊天里的高度，打开聊天点「确认这条路线」",
            "即可出发。想换路线就重新按 G。"),
        new Chapter("次数与豪赌",
            "§e屏幕下方的「骰子 2/3」表示还可投 2 次。",
            "开局每 90 秒恢复 1 次，满 3 次暂停。",
            "连续投掷不重置计时，右侧任务最多减半。",
            "§e更多操作 → 豪赌",
            "普通场景投出至少 3 点，且冷却结束时可用。",
            "一半概率翻倍，另一半只剩 1 点。",
            "§e放弃投掷会清掉本轮点数，不退次数。",
            "只想改方向时，用首页的「清空」即可。"),
        new Chapter("找不到安全落点",
            "§e默认落在目标区块最高的安全位置。",
            "地下探索可选「更多操作 → 当前楼层」。",
            "附近没有安全站位时，会自动改找顶部。",
            "§e三个不同目标都不安全时，试试「脱困」。",
            "主世界没有陆地落点时，会尝试搭海面浮台。",
            "§e要塞里想小步探索？",
            "结算完投掷后打开「精细开关」，每 15 秒",
            "可以移动到相邻区块。再次点击关闭。"),
        new Chapter("组队与事件",
            "§e全队一起移动，由一人操作骰子。",
            "若本轮无人操作，点「投掷 / 接手」沿用点数。",
            "出发前有 3 秒倒计时，点「取消出发」",
            "可保留点数。房主可在更多操作里开启仲裁。",
            "§e收到事件提示后，打开「更多操作」。",
            "遇到二选一事件，可领 3 个面包或接受挑战。",
            "挑战要求留在本区块生存 30 秒，成功可获",
            "一次投掷。死亡或离开会失败，也可放弃事件。"),
        new Chapter("末地行动",
            "§e出生平台  ·  更多操作 → 登陆主岛",
            "先结算本轮投掷，再从出生平台登陆。",
            "§e龙战  ·  首页 → 紧急闪避",
            "看到「闪避就绪」时，遇险可尝试闪到安全邻区。",
            "§e外岛  ·  先检测落点",
            "按陆地消耗点数，终点必须落在陆地上。",
            "用「转向顺序」切换先走东西还是先走南北。",
            "有返程机会时，可在更多操作里点「安全返程」。")
    };
    private boolean abandon;

    private DiceScreen() { super(Component.literal("单区块骰子生存")); }

    @SubscribeEvent
    public static void tickClient(ClientTickEvent.Post event) {
        Minecraft mc=Minecraft.getInstance();
        boolean down=InputConstants.isKeyDown(InputConstants.KEY_G);
        if (down && !pressed && mc.gui.screen()==null && mc.player!=null && mc.player.isAlive()
                && !mc.player.isSpectator() && mc.getConnection()!=null) {
            var connection=mc.getConnection();
            var result=connection.commandSuggestions().parse("dice",connection.getSuggestionsProvider());
            if (result.parseResults().getContext().getRootNode().getChild("dice")!=null) {
                mc.gui.setScreen(new DiceScreen());
            }
        }
        pressed=down;
    }

    @Override public boolean isPauseScreen() { return false; }

    private Button button(int x, int y, int w, String label, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> click.run())
                .bounds(left+x, top+y, w, 20).build());
    }

    private void show(Page next) {
        if (next == Page.GUIDE) previous = page;
        page = next;
        abandon = false;
        rebuildWidgets();
    }

    private void send(String command) {
        var connection=Minecraft.getInstance().getConnection();
        onClose();
        if (connection!=null) connection.sendCommand("dice "+command);
    }

    private void adjust(int x, int z) {
        int nx=east+x*stride, nz=south+z*stride;
        if (Math.abs(nx)+Math.abs(nz)>96) return;
        east=nx;
        south=nz;
        refresh();
    }

    private void refresh() {
        preview.active = depart.active = clear.active = east!=0 || south!=0;
        strideButton.setMessage(Component.literal("步长 ×"+stride));
    }

    @Override protected void init() {
        left = (width-288)/2;
        top = (height-208)/2;
        if (page != Page.GUIDE) button(196,0,92,"§e玩法说明书",()->show(Page.GUIDE));
        switch (page) {
            case ROUTE -> route();
            case MORE -> more();
            case GUIDE -> {
                button(0,188,78,"上一页",()->{chapter--; rebuildWidgets();}).active = chapter>0;
                button(84,188,120,previous==Page.ROUTE?"返回路线":"返回更多操作",()->show(previous));
                button(210,188,78,"下一页",()->{chapter++; rebuildWidgets();}).active = chapter<GUIDE.length-1;
            }
        }
    }

    private void route() {
        button(0,30,180,"§e投掷 / 接手",()->send("roll"));
        button(186,30,102,"更多操作…",()->show(Page.MORE));
        button(50,82,46,"北 ↑",()->adjust(0,-1));
        button(0,106,46,"← 西",()->adjust(-1,0));
        clear = button(50,106,46,"清空",()->{east=south=0; refresh();});
        button(100,106,46,"东 →",()->adjust(1,0));
        button(50,130,46,"南 ↓",()->adjust(0,1));
        strideButton = button(158,82,130,"",()->{stride=stride==1?5:stride==5?10:1; refresh();});
        preview = button(158,106,130,"检测落点",()->send("preview "+east+" "+south));
        depart = button(158,130,130,"确认出发（3 秒）",()->send("move "+east+" "+south));
        button(0,188,92,"取消出发",()->send("cancel"));
        button(98,188,92,"紧急闪避",()->send("dodge"));
        button(196,188,92,"返回游戏",this::onClose);
        refresh();
    }

    private void action(int col, int row, String label, String command) {
        button(col*98,42+row*24,92,label,()->send(command));
    }

    private void more() {
        action(0,0,"当前楼层","here");
        action(1,0,"地表","surface");
        action(2,0,"脱困","rescue");
        action(0,1,"精细开关","fine");
        action(1,1,"转向顺序","turn");
        action(2,1,"豪赌","bet");
        action(0,3,"领取食物","food");
        action(1,3,"接受挑战","defend");
        action(2,3,"放弃事件","skip");
        action(0,4,"登陆主岛","land");
        action(1,4,"安全返程","return");
        action(2,4,"个人统计","stats");
        action(0,5,"房主仲裁","arbitrate");
        action(1,5,"聊天菜单","menu");
        button(196,162,92,abandon?"§c确认放弃":"放弃投掷",()->{
            if (abandon) send("abandon");
            else { abandon=true; rebuildWidgets(); }
        });
        button(0,188,288,"返回路线",()->show(Page.ROUTE));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        g.fill(left-8,top-8,left+296,top+216,0xEB111723);
        g.horizontalLine(left, left+287, top+24, 0xFF796342);
        if (page == Page.GUIDE) {
            Chapter entry = GUIDE[chapter];
            g.text(font,"玩法说明书  /  "+entry.title(),left,top+6,GOLD);
            g.text(font,(chapter+1)+" / "+GUIDE.length,left+250,top+6,0xFFCCCCCC);
            for (int i=0; i<entry.lines().length; i++)
                g.text(font,entry.lines()[i],left+4,top+36+i*18,0xFFE1E8F2);
        } else if (page == Page.MORE) {
            g.text(font,abandon?"放弃本轮点数，不退投掷次数！":"更多操作",left,top+6,abandon?0xFFFF8888:GOLD);
            g.text(font,"移动与投掷",left,top+29,0xFFB2D8FF);
            g.text(font,"事件、末地与其他",left,top+98,0xFFB2D8FF);
        } else {
            g.text(font,"单区块骰子生存",left,top+6,GOLD);
            int length = Math.abs(east)+Math.abs(south);
            String summary = length==0 ? "投出点数后，点击方向规划路线"
                    : (east<0?"西 ":"东 ")+Math.abs(east)+(south<0?"   北 ":"   南 ")+Math.abs(south)
                    +"   ·   "+length+" 区块   ·   "+length*16+" 格";
            g.centeredText(font,summary,width/2,top+61,0xFFB2D8FF);
            g.centeredText(font,"豪赌、脱困、事件和末地选项在「更多操作」",width/2,top+166,0xFFBDC6D5);
        }
        super.extractRenderState(g);
    }
}
