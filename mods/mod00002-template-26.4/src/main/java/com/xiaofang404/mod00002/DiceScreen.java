package com.xiaofang404.mod00002;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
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
    private Button preview, strideButton;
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

    private Button button(int col,int row,int span,String label,Runnable click) {
        int x=(width-304)/2+col*76, y=(height-210)/2+row*23;
        return addRenderableWidget(Button.builder(Component.literal(label),b->click.run())
                .bounds(x,y,76*span-3,20).build());
    }
    private void action(int col,int row,String label,String command) {
        button(col,row,1,label,()->send(command));
    }
    private void send(String command) {
        var connection=Minecraft.getInstance().getConnection();
        onClose();
        if (connection!=null) connection.sendCommand("dice "+command);
    }
    private void adjust(int x,int z) {
        int nx=east+x*stride,nz=south+z*stride;
        if (Math.abs(nx)+Math.abs(nz)>96) return;
        east=nx;
        south=nz;
        refresh();
    }
    private void refresh() {
        int length=Math.abs(east)+Math.abs(south);
        preview.setMessage(Component.literal((east<0?"西 ":"东 ")+Math.abs(east)
                +(south<0?"   北 ":"   南 ")+Math.abs(south)+"  ·  "+length+" 区块  ·  "+length*16+" 格  §e检测落点"));
        strideButton.setMessage(Component.literal("步长 ×"+stride));
    }
    @Override protected void init() {
        button(0,0,4,"§6单区块骰子生存    §7·    G 打开    Esc 关闭",this::onClose);
        action(0,1,"投掷 / 接手","roll");
        action(1,1,"豪赌","bet");
        action(2,1,"取消出发","cancel");
        action(3,1,"紧急闪避","dodge");
        preview=button(0,2,4,"",()->{if(east!=0 || south!=0) send("preview "+east+" "+south);});
        strideButton=button(0,3,1,"",()->{stride=stride==1?5:stride==5?10:1;refresh();});
        button(1,3,1,"北 ↑",()->adjust(0,-1));
        button(2,3,1,"清空路线",()->{east=south=0;refresh();});
        action(3,3,"转向顺序","turn");
        button(0,4,1,"← 西",()->adjust(-1,0));
        button(1,4,1,"南 ↓",()->adjust(0,1));
        button(2,4,1,"东 →",()->adjust(1,0));
        button(3,4,1,"§a确认出发",()->{if(east!=0 || south!=0) send("move "+east+" "+south);});
        action(0,5,"当前楼层","here");
        action(1,5,"地表","surface");
        action(2,5,"精细开关","fine");
        action(3,5,"脱困","rescue");
        action(0,6,"登陆主岛","land");
        action(1,6,"安全返程","return");
        action(2,6,"房主仲裁","arbitrate");
        action(3,6,"个人统计","stats");
        action(0,7,"领取食物","food");
        action(1,7,"接受挑战","defend");
        action(2,7,"放弃事件","skip");
        action(3,7,"聊天菜单","menu");
        button(0,8,2,abandon?"§c再次点击确认放弃":"放弃投掷（不退次数）",()->{
            if (abandon) send("abandon");
            else { abandon=true; rebuildWidgets(); }
        });
        button(2,8,2,"返回游戏",this::onClose);
        refresh();
    }
}
