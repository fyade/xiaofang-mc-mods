package com.xiaofang404.mod00002.dice;

import com.google.gson.Gson;
import com.xiaofang404.mod00002.Mod00002;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.ClickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Enemy;
import static net.minecraft.commands.Commands.*;
import static net.minecraft.commands.arguments.IntegerArgument.getInteger;
import static net.minecraft.commands.arguments.IntegerArgument.integer;
import static com.xiaofang404.mod00002.dice.DiceGame.*;

@EventBusSubscriber(modid = Mod00002.MODID)
public final class DiceServer {
    private static final Gson JSON = new Gson();
    private static final Random RANDOM = new Random();
    private static DiceServer active;
    private static int startRetryTicks;
    private final MinecraftServer server;
    private final DiceGame game;
    private Chunk current;
    private UUID owner;
    private static final int DEPARTURE_TICKS = 3 * 20;
    private int idle, countdown, clock;
    private record RecoveryNotice(Scene scene, int until, String message) {}
    private final Deque<RecoveryNotice> recoveryNotices = new ArrayDeque<>();

    private void reportRecovery(String message) {
        if (recoveryNotices.size() >= 3) recoveryNotices.removeFirst();
        recoveryNotices.addLast(new RecoveryNotice(game.scene(), clock + 100, message));
    }
    private Chunk target;
    private List<UUID> passengers = List.of();
    private final Set<Chunk> checked = new HashSet<>();
    private static final String END="minecraft:the_end", NETHER="minecraft:the_nether";
    private static class Progress {
        Chunk home, last, landing, accident;
        int stones, challenge, scans, cancellations;
        boolean arbitration;
        Set<String> placed=new HashSet<>();
        Set<String> planted=new HashSet<>();
        Map<String,Set<Long>> trunks=new HashMap<>();
        Map<UUID,int[]> stats=new HashMap<>();
        Map<String,int[]> byStage=new HashMap<>();
        long committed, counted;
        int accidentY=64, lastY=64, homeY=64, landingY=64;
        Integer floor;
        Chunk movingFrom, movingTo;
        boolean reverse;
        Chunk scannedEnd;
        int scannedCost;
        boolean scannedReverse;
        boolean returnAvailable;
        int fineProgress=-1;
        Set<UUID> waitingRespawn=new HashSet<>();
        Set<Chunk> unsafe=new HashSet<>();
        Set<Chunk> exploredRescue=new LinkedHashSet<>();
        Chunk rescueFound;
    }
    private Progress progress;
    private record World(Chunk current, Save state, Set<Chunk> checked, List<Long> platform, Progress progress) {}
    private Integer height;
    private ThrowSession throwing;
    private final ChallengeHud hud = new ChallengeHud();
    private int dodgeRetry;
    private boolean syncing;
    private int portalTicks;
    private Chunk portalDestination;
    private int portalY;
    private List<UUID> portalTeam=List.of();
    private UUID portalInitiator;
    private net.minecraft.world.level.portal.TeleportTransition portalTransition;
    private final Map<UUID,Integer> protection=new HashMap<>();
    private final Map<UUID,int[]> cursor=new HashMap<>();
    private final Set<UUID> respawning=new HashSet<>();
    private ServerLevel level() { return level(current); }
    private ServerLevel level(Chunk c) {
        return Objects.requireNonNull(server.getLevel(switch(c.dimension()) {
            case END -> Level.END;
            case NETHER -> Level.NETHER;
            default -> Level.OVERWORLD;
        }));
    }
    private Chunk at(BlockPos pos) { return new Chunk(current.dimension(),pos.getX()>>4,pos.getZ()>>4); }
    private int[] stats(ServerPlayer p) { return progress.stats.computeIfAbsent(p.getUUID(),k->new int[6]); }
    private final List<Long> platform = new ArrayList<>();
    private boolean rafting;

    private DiceServer(MinecraftServer server, World world) {
        this.server = server;
        current = world.current;
        progress=world.progress==null?new Progress():world.progress;
        if (progress.home==null) progress.home=current;
        game = world.state == null ? new DiceGame(current) : new DiceGame(world.state);
        game.restoreFine(progress.fineProgress);
        respawning.addAll(progress.waitingRespawn);
        height=progress.floor;
        if (progress.movingFrom!=null) {
            current=progress.movingFrom;
            progress.movingFrom=progress.movingTo=null;
        }
        checked.addAll(world.checked);
        if (world.platform!=null) platform.addAll(world.platform);
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("mod00002-dice.json");
    }

    @SubscribeEvent
    public static void load(ServerStartedEvent event) {
        active = null;
        startRetryTicks = 0;
        MinecraftServer server = event.getServer();
        if (Files.notExists(file(server))) return;
        try {
            active = new DiceServer(server,JSON.fromJson(Files.readString(file(server)),World.class));
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("无法读取骰子挑战存档，已阻止覆盖",e);
        }
    }

    private boolean save() {
        progress.fineProgress=game.fineTicks();
        progress.waitingRespawn=new HashSet<>(respawning);
        progress.floor=height;
        Path path = file(server);
        Path temp = path.resolveSibling("mod00002-dice.tmp");
        try {
            Files.writeString(temp,JSON.toJson(new World(current,game.save(),checked,platform,progress)));
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            Mod00002.LOGGER.error("保存骰子挑战失败",e);
            say("骰子挑战保存失败，请检查服务器日志");
            return false;
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        if (active != null) {
            active.closeThrow();
            active.save();
        }
        active = null;
    }

    private static Chunk chunk(BlockPos pos) {
        return new Chunk("minecraft:overworld",pos.getX() >> 4,pos.getZ() >> 4);
    }

    private List<ServerPlayer> team() {
        return server.getPlayerList().getPlayers().stream().filter(p -> !p.isSpectator()).toList();
    }
    private void say(String message) {
        for (ServerPlayer p : team()) p.sendSystemMessage(Component.literal("[骰子] "+message));
    }
    private static int error(ServerPlayer p, String message) {
        p.sendSystemMessage(Component.literal(message));
        return 0;
    }

    private static int startChallenge(MinecraftServer server, ServerPlayer player, boolean retry) {
        if (active != null || player.isSpectator() || !player.isAlive() || player.level()!=server.overworld())
            return error(player,"只能在主世界首次开启挑战");
        var challenge = new DiceServer(server,new World(chunk(player.blockPosition()),null,Set.of(),List.of(),null));
        challenge.progress.homeY = player.blockPosition().getY();
        if (!challenge.initializeTeam()) {
            if (!retry) error(player,"当前区块无法安置全队，请移动到安全位置");
            startRetryTicks=100;
            return 0;
        }
        active = challenge;
        if (!challenge.save()) {
            active = null;
            // Avoid repeatedly relocating players if the save directory is unwritable.
            startRetryTicks=-1;
            return 0;
        }
        challenge.team().forEach(DieItem::issue);
        challenge.say("单区块挑战已开启！按 G 打开「玩法说明书」，或手持骰子右键投掷。");
        return 1;
    }

    private static void autoStart(MinecraftServer server) {
        if (!server.isSingleplayer() || startRetryTicks<0) return;
        if (startRetryTicks>1) {
            startRetryTicks--;
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!server.isSingleplayerOwner(player.nameAndId()) || player.isSpectator()
                    || !player.isAlive() || player.level()!=server.overworld()) continue;
            startChallenge(server,player,startRetryTicks>0);
            return;
        }
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var root = literal("dice").executes(c -> {
            c.getSource().sendSuccess(() -> Component.literal(
                    "单人世界自动开局 | roll 投掷或接手 | bet 豪赌 | move <向东> <向南>（西北用负数）| cancel 取消出发"),false);
            return 1;
        });
        root.then(literal("start")
                .executes(c -> {
                    var server = c.getSource().getServer();
                    var entity = c.getSource().getEntity();
                    // The client command tree cannot represent a server-side ownership check.
                    if (entity != null && !(server.isSingleplayer() && entity instanceof ServerPlayer owner
                            && server.isSingleplayerOwner(owner.nameAndId()))) {
                        c.getSource().sendFailure(Component.literal("只有单人世界房主或服务器控制台可以开启挑战"));
                        return 0;
                    }
                    var player = entity instanceof ServerPlayer p ? p :
                            server.getPlayerList().getPlayers().stream().filter(p -> !p.isSpectator()
                                    && p.level()==server.overworld()).findFirst().orElse(null);
                    if (player == null) {
                        c.getSource().sendFailure(Component.literal("请先让一名玩家进入主世界"));
                        return 0;
                    }
                    return startChallenge(server,player,false);
                }));
        for (String verb : List.of("roll","bet","cancel","rescue","menu","fine","here","surface","abandon",
                "dodge","land","food","defend","skip","stats","arbitrate","return","north","south","west","east","go","reset","turn")) {
            root.then(literal(verb).executes(c -> run(c.getSource().getPlayerOrException(),verb,0,0)));
        }
        root.then(literal("preview").then(argument("east",integer(-96,96))
                .then(argument("south",integer(-96,96)).executes(c->run(c.getSource().getPlayerOrException(),
                        "preview",getInteger(c,"east"),getInteger(c,"south"))))));
        root.then(literal("move").then(argument("east",integer(-96,96))
                .then(argument("south",integer(-96,96))
                .executes(c -> run(c.getSource().getPlayerOrException(),"move",
                        getInteger(c,"east"),getInteger(c,"south"))))));
        root.then(literal("height").then(argument("y",integer(-64,319)).executes(c->
                run(c.getSource().getPlayerOrException(),"height",getInteger(c,"y"),0))));
        event.getDispatcher().register(root);
    }

    private static int run(ServerPlayer p, String verb, int dx, int dz) {
        if (active == null) return error(p,"尚未开启挑战");
        if (p.isSpectator() || !p.isAlive() || p.level()!=active.level())
            return error(p,"当前无法操作骰子");
        return active.command(p,verb,dx,dz);
    }

    static void useDie(ServerPlayer player) {
        run(player,"roll",0,0);
    }

    private void closeThrow() {
        if (throwing != null) throwing.close();
        throwing = null;
    }

    private void tickThrow(List<ServerPlayer> players) {
        if (throwing == null) return;
        ServerPlayer p = throwing.player;
        if (throwing.finished()) {
            closeThrow();
            return;
        }
        if (throwing.failed() || !players.contains(p) || !p.isAlive() || p.level()!=level()
                || !current.equals(throwing.chunk) || !game.rules().equals(throwing.rules)) {
            if (!throwing.displayed()) {
                owner=null;
                say("投掷中断，未消耗次数，请重新投掷");
            }
            closeThrow();
            return;
        }
        if (!throwing.advance()) return;
        Roll roll = game.settleRoll(throwing.points());
        idle = 0;
        for (var member : players) ChallengeHud.title(member,throwing.result());
        announceRoll(p,roll);
    }

    private void announceRoll(ServerPlayer p, Roll r) {
        if (progress.counted!=r.id()) {
            progress.counted=r.id();
            stats(p)[0]++;
            stats(p)[1]+=r.original();
            var rules=game.rules();
            int[] row=progress.byStage.computeIfAbsent(p.getUUID()+"/"+game.scene()+" "+game.stage(),k->new int[4]);
            row[0]++;
            row[1]+=r.original();
            if (r.original()==rules.min()) row[2]++;
            if (r.original()==rules.max()) row[3]++;
        }
        save();
    }

    private int command(ServerPlayer p, String verb, int dx, int dz) {
        if (throwing!=null && !throwing.displayed()) return error(p,"骰子还在滚动");
        if (portalDestination!=null) {
            if (!verb.equals("cancel")) return error(p,"全队正在准备过门");
            interrupt();
            say("已取消过门");
            return 1;
        }
        if (verb.equals("menu")) return menu(p);
        if (verb.equals("stats")) {
            int[] s=stats(p);
            progress.byStage.forEach((key,values)->{
                if (key.startsWith(p.getUUID()+"/")) p.sendSystemMessage(Component.literal(key.substring(37)
                        +" 平均 "+Math.round(10.0*values[1]/values[0])/10.0+" 最低点 "+values[2]+" 次 最高点 "+values[3]+" 次"));
            });
            p.sendSystemMessage(Component.literal("投掷 "+s[0]+"  均点 "+(s[0]==0?0:Math.round(10.0*s[1]/s[0])/10.0)
                    +"  豪赌胜负 "+s[2]+"/"+s[3]+"  死亡 "+s[4]+"  减免 "+s[5]+"秒"));
            return 1;
        }
        if (verb.equals("dodge")) return dodge(p);
        if (verb.equals("arbitrate") && server.isSingleplayerOwner(p.nameAndId())) {
            progress.arbitration=!progress.arbitration;
            say("房主仲裁 "+progress.arbitration);
            return 1;
        }
        if (verb.equals("arbitrate")) return error(p,"仅房主可调整仲裁");
        if (verb.equals("skip") || verb.equals("food") || verb.equals("defend")) {
            if (progress.challenge==0 || (!verb.equals("skip") && progress.challenge!=-1)) return error(p,"没有待选事件");
            progress.challenge=verb.equals("defend")?600:0;
            if (verb.equals("food")) give(p,new ItemStack(Items.BREAD,3));
            say(progress.challenge>0?"留在本区块生存30秒，死亡或离开即失败":"事件结束");
            save();
            return 1;
        }
        if (verb.equals("return") || verb.equals("land")) {
            if (target!=null || scanning || searching || loading!=null) return error(p,"请先结束当前移动");
            return verb.equals("return")?returnTrip(p):landing(p);
        }
        if (loading!=null) {
            if (!verb.equals("cancel")) return error(p,"正在检测落点");
            cancelLoad();
            scanning=searching=false;
            return 1;
        }
        if (scanning) return error(p,"正在逐区块扫描");
        if (searching) return error(p,"正在搜索安全地表");
        if (verb.equals("cancel")) {
            if (target == null) return error(p,"当前没有倒计时");
            if (progress.arbitration && progress.cancellations>=2 && !server.isSingleplayerOwner(p.nameAndId())
                    && team().stream().anyMatch(t->server.isSingleplayerOwner(t.nameAndId()))) return error(p,"由房主仲裁");
            progress.cancellations++;
            endCountdown();
            rafting = false;
            say("已取消，保留点数");
            return 1;
        }
        if (target != null || owner != null && !owner.equals(p.getUUID()))
            return error(p,"已有队友正在操作");
        Roll r = game.pool().pending();
        if (verb.equals("fine")) {
            if (game.fineTicks()>=0) { game.stopFine(); owner=null; height=null; }
            else {
                if (r!=null || !structure(p.blockPosition())) return error(p,"须位于要塞内且没有待结算投掷");
                game.startFine();
                height=p.blockPosition().getY();
            }
            save();
            p.sendSystemMessage(Component.literal(game.fineTicks()>=0?"已开启精细移动":"已关闭精细移动"));
            return 1;
        }
        if (verb.equals("turn")) {
            progress.reverse=!progress.reverse;
            p.sendSystemMessage(Component.literal(progress.reverse?"先南北，后东西":"先东西，后南北"));
            return 1;
        }
        if (verb.equals("here") || verb.equals("surface") || verb.equals("height")) {
            height=verb.equals("surface")?null:Integer.valueOf(verb.equals("height")?dx:p.blockPosition().getY());
            p.sendSystemMessage(Component.literal("目标高度 "+(height==null?"地表":height)));
            return 1;
        }
        if (verb.equals("abandon") && r!=null) {
            game.abandon(r.id());
            resetRound();
            save();
            return 1;
        }
        if (Set.of("north","south","west","east","reset","go").contains(verb)) {
            int[] v=cursor.computeIfAbsent(p.getUUID(),k->new int[2]);
            switch(verb) {
                case "north" -> v[1]--;
                case "south" -> v[1]++;
                case "east" -> v[0]++;
                case "west" -> v[0]--;
                case "reset" -> {v[0]=0; v[1]=0;}
                case "go" -> {return command(p,"move",v[0],v[1]);}
            }
            return menu(p);
        }
        if (game.fineTicks()>=0) {
            if (!(verb.equals("move") || verb.equals("preview")) || game.fineTicks()<300 || Math.abs(dx)+Math.abs(dz)!=1)
                return error(p,"精细模式每15秒可移动至相邻区块");
            owner=p.getUUID();
            idle=0;
            previewOnly=verb.equals("preview");
            return request(p,new Chunk(current.dimension(),current.x()+dx,current.z()+dz));
        }
        if (verb.equals("roll")) {
            if (r == null && game.pool().charges()==0) return error(p,"等待次数恢复");
            boolean takingOver = owner == null;
            owner = p.getUUID();
            idle = 0;
            if (r == null) throwing = new ThrowSession(p,current,game.rules());
            else {
                String status = takingOver ? "已接手 " : "本轮还有 ";
                p.sendSystemMessage(Component.literal(status+r.points()+" 点，按 G 选方向并确认出发，移动后再投。"));
            }
            return 1;
        }
        if (r == null || owner == null) return error(p,"请先 /dice roll 投掷或接手");
        if (verb.equals("bet")) {
            if (!game.canBet()) return error(p,"本轮不能豪赌");
            idle = 0;
            Roll result = game.bet(r.id(),RANDOM);
            checked.removeIf(c->current.distance(c)>result.points());
            progress.unsafe.retainAll(checked);
            progress.exploredRescue.removeIf(c->current.distance(c)>result.points());
            if (progress.rescueFound!=null && current.distance(progress.rescueFound)>result.points())
                progress.rescueFound=null;
            stats(p)[result.bet()==Bet.WON?2:3]++;
            for (var member : team()) ChallengeHud.title(member,
                    (result.bet()==Bet.WON?"§6豪赌成功 ":"§c豪赌失败 ")+result.points()+" 点");
            say("豪赌"+(result.bet()==Bet.WON?"成功":"失败")+"！"+r.original()+" → "+result.points());
            save();
            return 1;
        }
        if (verb.equals("rescue") && game.scene()==Scene.OUTER) return returnTrip(p);
        if (verb.equals("rescue")) {
            if (progress.unsafe.size()<3 && checked.size()<16) return error(p,"至少三个不同目标确认不安全后才可脱困");
            rescueQueue.clear();
            if (progress.rescueFound!=null) rescueQueue.add(progress.rescueFound);
            for (Chunk c:checked) {
                if (!progress.unsafe.contains(c) && !rescueQueue.contains(c)) rescueQueue.add(c);
            }
            int budget=16-progress.exploredRescue.size()+rescueQueue.size();
            for (int d=1;d<=r.points() && rescueQueue.size()<budget;d++) {
                for (int x=-d;x<=d && rescueQueue.size()<budget;x++) {
                    int z=d-Math.abs(x);
                    for (int offset : z==0 ? new int[]{0} : new int[]{z,-z}) {
                        Chunk candidate = new Chunk(current.dimension(),current.x()+x,current.z()+offset);
                        if (allowed(candidate) && !checked.contains(candidate) && !progress.exploredRescue.contains(candidate)
                                && rescueQueue.size()<budget) rescueQueue.add(candidate);
                    }
                }
            }
            idle=0;
            platformIndex=0;
            searching=true;
            return 1;
        }
        if (!verb.equals("move") && !verb.equals("preview")) return menu(p);
        previewOnly=verb.equals("preview");
        int cost = Math.abs(dx)+Math.abs(dz);
        if (game.scene()==Scene.OUTER) return scan(p,dx,dz);
        if (cost < 1 || cost > r.points()) return error(p,"路线距离须在 1～"+r.points()+" 之间");
        Chunk next = new Chunk(current.dimension(),current.x()+dx,current.z()+dz);
        return request(p,next);
    }

    private boolean previewOnly;
    private Chunk loading;
    private Runnable loaded;
    private java.util.concurrent.CompletableFuture<?> pendingChunk;
    private int waitTicks;
    private int request(ServerPlayer player,Chunk next) {
        if (!allowed(next)) return error(player,"仅可在主岛内移动");
        if (checked.size()>=16 && !checked.contains(next)) return error(player,"已达到目标上限，请重选或脱困");
        idle=0;
        queueLoad(next,()->prepare(player,next));
        return 1;
    }
    private void queueLoad(Chunk c,Runnable onReady) {
        loading=c;
        loaded=onReady;
        waitTicks=0;
    }
    private void cancelLoad() {
        pendingChunk=null;
        loaded=null;
        loading=null;
    }
    private void tickLoad() {
        if (loading==null) return;
        ServerPlayer operator=owner==null?null:server.getPlayerList().getPlayer(owner);
        if (operator==null || !operator.isAlive() || operator.isSpectator() || operator.level()!=level()) {
            interrupt();
            return;
        }
        var source=level(loading).getChunkSource();
        if (pendingChunk==null) {
            pendingChunk=source.getChunkFuture(loading.x(),loading.z(),
                    net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
            return;
        }
        if (pendingChunk.isDone() && !pendingChunk.isCompletedExceptionally()
                && source.getChunkNow(loading.x(),loading.z())!=null) {
            Runnable action=loaded;
            cancelLoad();
            idle=0;
            action.run();
        } else if (++waitTicks>=200 || pendingChunk.isCompletedExceptionally()) {
            cancelLoad();
            scanning=searching=false;
            say("区块加载未完成，未计为受阻，可保留点数重试");
        }
    }

    private int prepare(ServerPlayer p,Chunk next) {
        int dx=next.x()-current.x(), dz=next.z()-current.z();
        if (!allowed(next)) return error(p,"龙战期间只能在主岛移动");
        if (checked.size() >= 16 && !checked.contains(next)) return error(p,"本轮已检查16个目标，请重选已查位置");
        List<ServerPlayer> team = team();
        if (game.fineTicks()<0) {
            checked.add(next);
            progress.unsafe.remove(next);
        }
        var landing=routeSites(next,team.size());
        var options=landing.positions();
        if (options.isEmpty()) {
            if (game.fineTicks()<0) progress.unsafe.add(next);
            save();
            return error(p,"没有安全站位，请重选"+(progress.unsafe.size()>=3 || checked.size()>=16?"或输入 /dice rescue":""));
        }
        say((previewOnly?"路线预览 ":"准备出发 ")+(dx<0?"西":"东")+Math.abs(dx)+" "+(dz<0?"北":"南")+Math.abs(dz)
                +(landing.platform()?"，海面临时浮台":"")+"，落点 Y="+options.getFirst().getY()+"，共 "+(Math.abs(dx)+Math.abs(dz))+" 区块"
                +(game.scene()==Scene.OUTER?"，陆地消耗 "+landCost+" 点":""));
        if (previewOnly) {
            cursor.put(p.getUUID(),new int[]{dx,dz});
            p.sendSystemMessage(Component.literal("§a[确认这条路线]").withStyle(style->
                    style.withClickEvent(new ClickEvent.RunCommand("/dice move "+dx+" "+dz))));
            save();
            return 1;
        }
        beginDeparture(next,team);
        return 1;
    }

    private void beginDeparture(Chunk next, List<ServerPlayer> team) {
        idle = 0;
        passengers = ids(team);
        target = next;
        countdown = DEPARTURE_TICKS;
        showCountdown(team);
        say("3 秒后传送，按 G → 取消出发，或输入 /dice cancel");
    }

    private void showCountdown(List<ServerPlayer> team) {
        for (var player : team) ChallengeHud.departureTitle(player, countdown / 20);
    }

    private void endCountdown() {
        if (target == null) return;
        target = null;
        for (var id : passengers) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null) ChallengeHud.clearTitle(player);
        }
    }

    private final Deque<Chunk> rescueQueue = new ArrayDeque<>();
    private boolean searching;
    private int platformIndex;
    private static final int[][] DIRECTIONS={{1,0},{-1,0},{0,1},{0,-1}};

    private void search(List<ServerPlayer> players) {
        if (owner==null) {
            searching=false;
            return;
        }
        Chunk candidate=rescueQueue.poll();
        if (candidate==null) {
            if (platformIndex<DIRECTIONS.length) {
                int[] dir=DIRECTIONS[platformIndex++];
                Chunk adjacent=new Chunk(current.dimension(),current.x()+dir[0],current.z()+dir[1]);
                if (seaSites(adjacent,players.size()).isEmpty()) return;
                searching=false;
                rafting=true;
                say("没有安全站位，即将前往相邻临时平台");
                beginDeparture(adjacent,players);
                return;
            }
            searching=false;
            Roll original=game.pool().pending();
            Scene old=game.scene();
            boolean moved=old==Scene.ISLAND && progress.landing!=null && transfer(progress.landing,progress.landingY);
            if (!moved) moved=fallback();
            if (moved && game.scene()==old && original!=null) {
                game.finish(original,current,true,RANDOM);
                save();
            } else say("未找到平台，已保留原场景点数");
            return;
        }
        queueLoad(candidate,()->finishSearch(candidate,team()));
    }
    private void finishSearch(Chunk candidate,List<ServerPlayer> players) {
        if (!checked.contains(candidate)) progress.exploredRescue.add(candidate);
        if (sites(candidate,players.size()).isEmpty()) {
            progress.rescueFound=null;
            save();
            return;
        }
        progress.rescueFound=candidate;
        save();
        searching=false;
        say("找到安全地表，向东 "+(candidate.x()-current.x())+"，向南 "+(candidate.z()-current.z()));
        beginDeparture(candidate,players);
    }

    private List<BlockPos> seaSites(Chunk dest,int count) {
        if (dest.dimension().equals(NETHER)) {
            int base=Math.clamp(height==null?64:height,10,120);
            List<BlockPos> air=new ArrayList<>();
            for (int i=0;i<256;i++) {
                BlockPos floor=new BlockPos(dest.x()*16+i%16,base-1,dest.z()*16+i/16);
                if (!level().getWorldBorder().isWithinBounds(floor)) continue;
                boolean clear=true;
                for (int h=-2;h<=2;h++) {
                    if (!level().isEmptyBlock(floor.above(h))) {clear=false;break;}
                }
                for (int[] dir:DIRECTIONS) {
                    BlockPos side=floor.offset(dir[0],0,dir[1]);
                    if (!dest.equals(at(side))) {clear=false;break;}
                    for (int h=-1;h<=2;h++)
                        if (!level().getFluidState(side.above(h)).isEmpty()) clear=false;
                }
                if (clear && awayFromClouds(level(),floor.above())) air.add(floor.above());
                if (air.size()==count) return air;
            }
            return List.of();
        }
        if (!dest.dimension().equals("minecraft:overworld")) return List.of();
        ServerLevel level=server.overworld();
        List<BlockPos> spots=new ArrayList<>();
        for (int i=0;i<256;i++) {
            BlockPos floor=new BlockPos(dest.x()*16+(8+i%16)%16,level.getSeaLevel(),
                    dest.z()*16+(8+i/16)%16);
            if (!level.getWorldBorder().isWithinBounds(floor)
                    || !level.getBlockState(floor.below()).is(Blocks.WATER)
                    || !level.isEmptyBlock(floor) || !level.isEmptyBlock(floor.above())
                    || !level.isEmptyBlock(floor.above(2)) || !awayFromClouds(level,floor.above())) continue;
            spots.add(floor.above());
            if (spots.size()==count) return spots;
        }
        return List.of();
    }

    private boolean initializeTeam() {
        var players=team();
        if (players.isEmpty() || players.stream().anyMatch(p->!p.isAlive() || p.level()!=level())) return false;
        var spots=floorSites(level(),current,players.size(),progress.homeY,4);
        if (spots.isEmpty()) spots=sites(current,players.size());
        if (spots.isEmpty()) {
            spots=seaSites(current,players.size());
            if (spots.isEmpty() || !buildPlatform(level(),spots,platform)) return false;
        }
        var origins=players.stream().map(ServerPlayer::blockPosition).toList();
        for (int i=0;i<players.size();i++) {
            if (movePlayer(players.get(i),level(),spots.get(i))) continue;
            for (int j=0;j<i;j++) movePlayer(players.get(j),level(),origins.get(j));
            clearPlatform();
            return false;
        }
        progress.homeY=spots.getFirst().getY();
        return true;
    }

    private boolean buildPlatform(ServerLevel world,List<BlockPos> spots,List<Long> placed) {
        for (BlockPos pos:spots) {
            BlockPos floor=pos.below();
            if (!world.isEmptyBlock(floor) || !world.setBlockAndUpdate(floor,Blocks.BARRIER.defaultBlockState())) {
                removePlatform(world,placed);
                return false;
            }
            placed.add(floor.asLong());
        }
        return true;
    }

    private void removePlatform(ServerLevel world,List<Long> blocks) {
        for (long packed:blocks) {
            BlockPos pos=BlockPos.of(packed);
            if (world.getBlockState(pos).is(Blocks.BARRIER)) world.removeBlock(pos,false);
        }
        blocks.clear();
    }

    private void clearPlatform() {
        ServerLevel level=level();
        for (long packed : platform) {
            BlockPos pos=BlockPos.of(packed);
            if (level.getBlockState(pos).is(Blocks.BARRIER)) level.removeBlock(pos,false);
        }
        platform.clear();
    }

    private List<UUID> ids(List<ServerPlayer> team) {
        return team.stream().map(ServerPlayer::getUUID).toList();
    }

    private List<BlockPos> sites(Chunk destination, int count) {
        return sites(destination,count,false);
    }

    // Preview and departure use the same policy. Keep recovery and dodging local.
    private record Landing(List<BlockPos> positions, boolean platform) {}

    private Landing routeSites(Chunk destination, int count) {
        var solid=sites(destination,count,true);
        if (solid.isEmpty() && count>0 && destination.dimension().equals("minecraft:overworld") && allowed(destination))
            return new Landing(seaSites(destination,count),true);
        return new Landing(solid,false);
    }

    private List<BlockPos> sites(Chunk destination, int count, boolean preferTop) {
        if (!allowed(destination) || count<1) return List.of();
        ServerLevel level = level(destination);
        if (!preferTop && (height!=null || level.dimension()==Level.NETHER))
            return floorSites(level,destination,count,height==null?64:height,4);
        if (preferTop && height!=null) {
            var selected = floorSites(level,destination,count,height,4);
            if (!selected.isEmpty()) return selected;
        }
        if (level.dimension()==Level.NETHER) {
            // The heightmap points above the bedrock roof. Search below it instead.
            for (int y=125; y>level.getMinY(); y--) {
                var layer = floorSites(level,destination,count,y,0);
                if (!layer.isEmpty()) return layer;
            }
            return List.of();
        }
        int x = destination.x()*16, z = destination.z()*16;
        Map<Integer,List<BlockPos>> layers = new HashMap<>();
        List<BlockPos> best = List.of();
        var surface = preferTop ? Heightmap.Types.MOTION_BLOCKING : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        for (int i=0;i<256;i++) {
            int bx=x+((i%16+8)%16), bz=z+((i/16+8)%16);
            BlockPos column = new BlockPos(bx,0,bz);
            if (!level.getWorldBorder().isWithinBounds(column)) continue;
            BlockPos pos = level.getHeightmapPos(surface,column);
            if (!best.isEmpty() && pos.getY()<=best.getFirst().getY()) continue;
            BlockPos floor = pos.below();
            var state = level.getBlockState(floor);
            if (!state.isCollisionShapeFullBlock(level,floor) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CACTUS) || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) continue;
            if (!awayFromClouds(level,pos)) continue;
            var layer = layers.computeIfAbsent(pos.getY(), k -> new ArrayList<>());
            layer.add(pos);
            if (layer.size()==count) {
                if (!preferTop) return layer;
                best = layer;
            }
        }
        return best;
    }

    private void teleport(ServerPlayer p, BlockPos pos) {
        p.stopRiding();
        p.teleportTo(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);
        p.fallDistance = 0;
    }

    private void depart(List<ServerPlayer> team) {
        Chunk next = target;
        endCountdown();
        boolean rescue=rafting;
        rafting=false;
        if (!ids(team).equals(passengers) || team.stream().anyMatch(p -> !p.isAlive() || p.level()!=level())) {
            say("队伍状态改变，请重新出发");
            return;
        }
        var landing = rescue ? new Landing(seaSites(next,team.size()),true) : routeSites(next,team.size());
        var positions = landing.positions();
        if (positions.isEmpty()) {
            say("落点失效，保留点数");
            return;
        }
        progress.movingFrom=current;
        progress.movingTo=next;
        progress.lastY=team.getFirst().blockPosition().getY();
        if (!save()) {
            progress.movingFrom=progress.movingTo=null;
            say("无法保存移动前状态，已取消出发并保留点数");
            return;
        }
        List<Long> placed=new ArrayList<>();
        if (landing.platform() && !buildPlatform(level(),positions,placed)) {
            progress.movingFrom=progress.movingTo=null;
            say("浮台搭建失败，保留点数");
            return;
        }
        var oldPositions=team.stream().map(ServerPlayer::blockPosition).toList();
        for (int i=0;i<team.size();i++) {
            if (movePlayer(team.get(i),level(),positions.get(i))) continue;
            for (int j=0;j<i;j++) movePlayer(team.get(j),level(),oldPositions.get(j));
            for (long packed : placed) level().removeBlock(BlockPos.of(packed),false);
            progress.movingFrom=progress.movingTo=null;
            save();
            say("移动失败，已保留投掷");
            return;
        }
        progress.movingFrom=progress.movingTo=null;
        clearPlatform();
        platform.addAll(placed);
        progress.last=current;
        progress.challenge=0;
        if (game.fineTicks()>=0) {
            game.finishFine(current,next,structure(positions.getFirst()));
            current=next;
            resetRound();
            save();
            return;
        }
        current = next;
        progress.committed=game.pool().pending().id();
        Reward reward = game.finish(game.pool().pending(),next,rescue,RANDOM);
        ServerPlayer recipient = team.getFirst();
        if (reward.logs()>0) give(recipient,new ItemStack(Items.OAK_LOG,reward.logs()));
        if (reward.bonusCharge()) {
            reportRecovery("开局补偿 +1次");
            say("开局补偿一次投掷");
        }
        if (reward.event()==Event.SUPPLY) {
            give(recipient,new ItemStack(Items.BREAD,3));
            say("发现补给，获得面包 ×3");
        }
        if (reward.event()==Event.CHOICE) {
            progress.challenge=-1;
            say("按 G → 更多操作，领取面包 /dice food 或接受生存挑战 /dice defend");
        }
        if (reward.event()==Event.CHALLENGE) {
            progress.challenge=600;
            say("在此生存30秒换一次投掷，按 G → 更多操作 → 放弃事件，或用 /dice skip 放弃");
        }
        if (reward.fortressHint()) hint();
        resetRound();
        save();
    }

    private void give(ServerPlayer player, ItemStack stack) {
        if (!player.addItem(stack)) player.drop(stack,false,net.minecraft.util.Prediction.SERVER_ONLY);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (active == null) autoStart(event.getServer());
        if (active != null && active.server == event.getServer()) active.update();
    }

    private void update() {
        var players = team();
        hud.prune(players);
        if (players.isEmpty()) { interrupt(); return; }
        if (portalDestination!=null) {
            if (!ids(players).equals(portalTeam) || players.stream().anyMatch(t->!t.isAlive())) {
                interrupt();
                say("人员变化，取消过门");
            } else if (--portalTicks<=0) {
                Chunk dest=portalDestination;
                portalDestination=null;
                var leader=server.getPlayerList().getPlayer(portalInitiator);
                var transition=portalTransition;
                portalTransition=null;
                if (leader!=null && transition!=null && transfer(dest,portalY)) {
                    for (var member:players) member.setPortalCooldown();
                    transition.postTeleportTransition().onTransition(leader);
                    say("全队过门完成"+(onPlatform()?"，按 G → 更多操作 → 登陆主岛":""));
                } else say("目的地失效，取消过门");
            }
        }
        if (dodgeRetry>0 && --dodgeRetry==0 && game.scene()==Scene.ISLAND && !game.defeated()) {
            if (!evade()) say("仍无安全邻区，请尽快离开危险位置");
        }
        // A route prepared below gets a full first tick on the HUD.
        if (target!=null && --countdown>0 && countdown%20==0) showCountdown(players);
        boolean hadLoad=loading!=null;
        if (hadLoad) tickLoad();
        else if (scanning && owner!=null) scanTick();
        if (game.fineTicks()>=0 && clock%10==0 && players.stream().noneMatch(t->t.level()==level() && structure(t.blockPosition()))) {
            game.stopFine();
            height=null;
            interrupt();
        }
        if (progress.challenge>0 && --progress.challenge==0) {
            boolean granted = game.eventCharge();
            reportRecovery(granted ? "生存挑战 +1次" : "生存挑战完成 · 次数已满");
            say(granted?"挑战成功，恢复一次投掷":"挑战成功，投掷次数已满");
            save();
        }
        protection.replaceAll((id,t)->t-1);
        protection.values().removeIf(t->t<=0);
        if (owner != null && (++idle >= 600 || players.stream().noneMatch(p -> p.getUUID().equals(owner) && p.isAlive()))) {
            interrupt();
            if (game.pool().pending()!=null) say("手持骰子右键接手本轮点数");
        }
        if (searching && !hadLoad && loading==null) search(players);
        if (players.isEmpty()) return;
        int beforeTick = game.pool().charges();
        game.tick();
        if (game.pool().charges() > beforeTick) reportRecovery("计时结束 +1次");
        tickThrow(players);
        clock++;
        while (!recoveryNotices.isEmpty() && recoveryNotices.getFirst().until() <= clock)
            recoveryNotices.removeFirst();
        if (target != null && (!ids(players).equals(passengers) || countdown<=0)) depart(players);
        if (!settleArrivals(players)) return;
        for (ServerPlayer p : players) {
            if (!p.isAlive()) continue;
            confine(p);
            updateHud(p);
            if (clock%10!=0) continue;
            if (clock%20==0) {
                var biome=level().getBiome(p.blockPosition()).unwrapKey();
                biome.ifPresent(k->award(p,Action.BIOME,k.toString()));
            }
            // Finish the throw under the rules it started with before applying gear upgrades.
            if (throwing!=null && !throwing.displayed()) continue;
            for (int i=0;i<p.getInventory().getContainerSize();i++) {
                ItemStack stack = p.getInventory().getItem(i);
                if (stack.isEmpty()) continue;
                game.acquired(stack.is(ItemTags.LOGS)||stack.is(ItemTags.PLANKS),
                        stack.has(net.minecraft.core.component.DataComponents.FOOD));
                if (stack.is(Items.IRON_INGOT)) game.milestone(Stage.IRON);
                if (stack.is(Items.DIAMOND)) game.milestone(Stage.DIAMOND);
                if (stack.is(Items.ENDER_EYE)) game.milestone(Stage.EYE);
            }
        }
        if (clock%600==0) save();
    }

    private boolean settleArrivals(List<ServerPlayer> players) {
        var arrivals=players.stream().filter(p->p.isAlive() &&
                (respawning.contains(p.getUUID()) || p.level()!=level())).toList();
        if (arrivals.isEmpty()) return true;
        var residents=players.stream().filter(p->p.isAlive() && !arrivals.contains(p)).toList();
        int needed=arrivals.size();
        List<BlockPos> free=List.of();
        for (int count=needed;count<=needed+residents.size()*4;count++) {
            var options=sites(current,count);
            if (options.isEmpty()) options=floorSites(level(),current,count,progress.accidentY,96);
            if (options.isEmpty()) break;
            free=options.stream().filter(pos->residents.stream().noneMatch(p->
                    p.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos).expandTowards(0,1,0)))).toList();
            if (free.size()>=needed) break;
        }
        if (free.size()<needed) {
            if (clock%20==0) {
                // Reposition the entire team if residents occupy the only safe floor.
                var all=players.stream().filter(ServerPlayer::isAlive).toList();
                var spots=sites(current,all.size());
                if (spots.isEmpty()) spots=floorSites(level(),current,all.size(),progress.accidentY,96);
                if (spots.isEmpty()) {
                    boolean accident=current.equals(progress.accident);
                    if (fallback() && accident && !current.equals(progress.accident)) {
                        progress.returnAvailable=game.pool().charges()==0 && game.pool().pending()==null;
                        save();
                    }
                }
                else {
                    syncing=true;
                    try {
                        for (int i=0;i<all.size();i++) {
                            ServerPlayer member=all.get(i);
                            if (movePlayer(member,level(),spots.get(i)) && respawning.remove(member.getUUID()))
                                protection.put(member.getUUID(),100);
                        }
                    } finally {syncing=false;}
                }
            }
            return false;
        }
        syncing=true;
        try {
            for (int i=0;i<needed;i++) {
                ServerPlayer p=arrivals.get(i);
                if (!movePlayer(p,level(),free.get(i))) return false;
                if (respawning.remove(p.getUUID())) protection.put(p.getUUID(),100);
            }
        } finally {syncing=false;}
        return true;
    }

    private void confine(ServerPlayer p) {
        double margin = p.getBbWidth()/2.0+0.001;
        int x=current.x()*16, z=current.z()*16;
        double nx=Math.clamp(p.getX(),x+margin,x+16-margin);
        double nz=Math.clamp(p.getZ(),z+margin,z+16-margin);
        if (nx==p.getX() && nz==p.getZ()) return;
        if (!current.equals(at(p.blockPosition()))) {
            var safe=sites(current,1);
            if (!safe.isEmpty()) {
                teleport(p,safe.getFirst());
                return;
            }
        }
        p.stopRiding();
        p.teleportTo(nx,p.getY(),nz);
        p.fallDistance=0;
    }

    private static boolean outside(net.minecraft.world.entity.player.Player player, BlockPos pos) {
        return active!=null && player instanceof ServerPlayer p && !p.isSpectator()
                && (p.level()!=active.level() || !active.at(pos).equals(active.current));
    }

    @SubscribeEvent
    public static void mine(BreakBlockEvent e) {
        if (outside(e.getPlayer(),e.getPos())) { e.setCanceled(true); return; }
        if (active==null || !(e.getPlayer() instanceof ServerPlayer p) || p.isSpectator()) return;
        var a=active;
        String key=a.current.dimension()+e.getPos().asLong();
        boolean artificial=a.progress.placed.remove(key);
        if (e.getState().is(net.minecraft.tags.BlockTags.LOGS)) {
            a.cutLog(p,e.getPos(),artificial);
            return;
        }
        if (artificial || p.isCreative()) return;
        if (e.getState().is(Blocks.STONE) && ++a.progress.stones>=10) {
            a.progress.stones=0;
            a.award(p,Action.TEN_STONES,"");
        }
    }
    private String column(BlockPos pos) {
        return current.dimension()+"/"+pos.getX()+"/"+pos.getZ();
    }
    // Require an upright trunk rooted in dirt and a canopy. Track the original
    // blocks so cutting the bottom first cannot lose the completion reward.
    private void cutLog(ServerPlayer player,BlockPos pos,boolean placed) {
        String id=column(pos);
        if (placed || player.isCreative() || progress.planted.contains(id)) {
            progress.trunks.remove(id);
            return;
        }
        Set<Long> logs=progress.trunks.get(id);
        if (logs==null) {
            BlockPos root=pos;
            while (root.getY()>level().getMinY() &&
                    level().getBlockState(root.below()).is(net.minecraft.tags.BlockTags.LOGS)) root=root.below();
            if (!level().getBlockState(root.below()).is(net.minecraft.tags.BlockTags.DIRT)) return;
            logs=new HashSet<>();
            BlockPos top=root;
            while (level().getBlockState(top).is(net.minecraft.tags.BlockTags.LOGS)) {
                if (progress.placed.contains(current.dimension()+top.asLong())) return;
                logs.add(top.asLong());
                top=top.above();
            }
            if (logs.size()<3 || !level().getBlockState(top).is(net.minecraft.tags.BlockTags.LEAVES)) return;
            progress.trunks.put(id,logs);
        }
        if (logs.remove(pos.asLong()) && logs.isEmpty()) {
            progress.trunks.remove(id);
            award(player,Action.TREE,"");
        }
    }
    @SubscribeEvent
    public static void place(BlockEvent.EntityPlaceEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && outside(p,e.getPos())) {e.setCanceled(true);return;}
        if (active!=null && e.getLevel()==active.level()) {
            active.progress.placed.add(active.current.dimension()+e.getPos().asLong());
            if (e.getPlacedBlock().is(net.minecraft.tags.BlockTags.SAPLINGS))
                active.progress.planted.add(active.column(e.getPos()));
        }
    }
    @SubscribeEvent
    public static void interact(PlayerInteractEvent.RightClickBlock e) {
        if (e.getItemStack().getItem() instanceof net.minecraft.world.item.BucketItem
                && !e.getItemStack().is(Items.BUCKET) && e.getFace()!=null
                && outside(e.getEntity(),e.getPos().relative(e.getFace()))) {
            e.setCanceled(true);
            return;
        }
        if (outside(e.getEntity(),e.getPos()) && !(e.getItemStack().is(Items.ENDER_EYE)
                && e.getLevel().getBlockState(e.getPos()).is(Blocks.END_PORTAL_FRAME))) e.setCanceled(true);
    }

    private void interrupt() {
        closeThrow();
        cancelLoad();
        portalTransition=null;
        portalDestination=null;
        owner=null;
        endCountdown();
        rafting=searching=scanning=false;
        rescueQueue.clear();
    }
    @SubscribeEvent
    public static void bucket(PlayerInteractEvent.RightClickItem e) {
        if (active==null || !(e.getEntity() instanceof ServerPlayer p) || p.isSpectator()
                || !(e.getItemStack().getItem() instanceof net.minecraft.world.item.BucketItem)) return;
        boolean empty=e.getItemStack().is(Items.BUCKET);
        var hit=p.pick(p.blockInteractionRange(),1.0F,empty);
        if (hit instanceof net.minecraft.world.phys.BlockHitResult block &&
                hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK) {
            BlockPos pos=block.getBlockPos();
            if (outside(p,pos) || (!empty && outside(p,pos.relative(block.getDirection())))) e.setCanceled(true);
        }
    }
    private void resetRound() {
        interrupt();
        cursor.clear();
        checked.clear();
        progress.unsafe.clear();
        progress.exploredRescue.clear();
        progress.rescueFound=null;
        progress.scans=progress.cancellations=0;
        progress.scannedEnd=null;
        if (game.fineTicks()<0) height=null;
    }
    private boolean allowed(Chunk c) {
        return !END.equals(c.dimension()) || game.scene()!=Scene.ISLAND ||
                (long)c.x()*c.x()+(long)c.z()*c.z()<=100;
    }
    private boolean awayFromClouds(ServerLevel world,BlockPos pos) {
        var body=new net.minecraft.world.phys.AABB(pos).expandTowards(0,1,0);
        return world.getEntitiesOfClass(net.minecraft.world.entity.AreaEffectCloud.class,body.inflate(0.5)).isEmpty();
    }
    private List<BlockPos> floorSites(ServerLevel world,Chunk c,int count,int y,int range) {
        for (int d=0;d<=range*2;d++) {
            int h=y+(d%2==0?d/2:-(d+1)/2);
            if (h<=world.getMinY() || h>=world.getMaxY() || (world.dimension()==Level.NETHER && h>=126)) continue;
            List<BlockPos> result=new ArrayList<>();
            for (int i=0;i<256;i++) {
                BlockPos pos=new BlockPos(c.x()*16+(i%16+8)%16,h,c.z()*16+(i/16+8)%16);
                if (!world.getWorldBorder().isWithinBounds(pos) || !world.isEmptyBlock(pos) || !world.isEmptyBlock(pos.above())) continue;
                var floor=world.getBlockState(pos.below());
                if (!floor.isCollisionShapeFullBlock(world,pos.below()) || floor.is(Blocks.MAGMA_BLOCK)
                        || floor.is(Blocks.CACTUS) || floor.is(Blocks.BEDROCK) && h>120) continue;
                if (!awayFromClouds(world,pos)) continue;
                result.add(pos);
                if (result.size()==count) return result;
            }
        }
        return List.of();
    }
    private boolean structure(BlockPos pos) {
        if (game.scene()!=Scene.NORMAL) return false;
        var key=level().dimension()==Level.NETHER?BuiltinStructures.FORTRESS:BuiltinStructures.STRONGHOLD;
        Structure s=level().registryAccess().lookupOrThrow(Registries.STRUCTURE).getValue(key);
        return s!=null && level().structureManager().getStructureAt(pos,s)!=null;
    }
    private void hint() {
        var holder=level().registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.FORTRESS);
        BlockPos start=team().getFirst().blockPosition();
        var found=level().getChunkSource().getGenerator().findNearestMapStructure(level(),HolderSet.direct(holder),start,64,false);
        if (found==null) {say("附近未发现下界要塞");return;}
        var delta=found.getFirst().subtract(start);
        say("下界要塞在"+(delta.getX()<0?"西":"东")+(delta.getZ()<0?"北":"南")+"方向，约 "
                +Math.round(Math.hypot(delta.getX(),delta.getZ())/16)+" 区块");
    }
    private void updateHud(ServerPlayer p) {
        var view = hud.begin(p,current);
        if (clock % 5 == 0) view.recovery(game, progress.stones, progress.challenge,
                recoveryNotices.stream().filter(n -> n.scene() == game.scene()).map(RecoveryNotice::message).toList());
        if (portalDestination!=null) view.timer("全队过门",portalTicks,60);
        view.timer("生存挑战",progress.challenge,600);
        view.timer("保护",protection.getOrDefault(p.getUUID(),0),100);
        view.timer("闪避复查",dodgeRetry,59);
        if (loading!=null) view.timer("落点检测超时",200-waitTicks,200);
        if (game.scene()==Scene.ISLAND && !game.defeated()) view.timer("闪避",game.dodgeTicks(),900);
        var operator = owner==null ? null : server.getPlayerList().getPlayer(owner);
        if (operator!=null && (throwing==null || throwing.displayed()))
            view.timer(operator.getName().getString()+" 操作权",600-idle,600);
        view.status(game,clock,throwing!=null && !throwing.displayed(),
                target!=null || portalDestination!=null,operator==null);
        view.finish();
    }
    private int menu(ServerPlayer p) {
        int[] v=cursor.computeIfAbsent(p.getUUID(),k->new int[2]);
        var line=Component.literal((progress.reverse?"§e先南北 ":"§e先东西 ")+"东 "+v[0]+" 南 "+v[1]+"  距离 "+(Math.abs(v[0])+Math.abs(v[1]))
                +"  高度 "+(height==null?"地表":height)+"\n");
        for (String pair : ("投掷/roll 豪赌/bet 西/west 北/north 南/south 东/east 清空/reset 确认/go 取消/cancel "
                +"转向/turn 同层/here 地表/surface 精细/fine 脱困/rescue 登陆/land 闪避/dodge 返程/return 统计/stats").split(" ")) {
            var parts=pair.split("/");
            line.append(Component.literal("§b["+parts[0]+"] ").withStyle(s->s.withClickEvent(new ClickEvent.RunCommand("/dice "+parts[1]))));
        }
        p.sendSystemMessage(line);
        return 1;
    }

    private boolean scanning;
    private int routeX,routeZ,landCost;
    private Chunk step;
    private int scan(ServerPlayer player,int dx,int dz) {
        Chunk dest=new Chunk(END,current.x()+dx,current.z()+dz);
        if (dest.equals(progress.scannedEnd) && progress.reverse==progress.scannedReverse) {
            landCost=progress.scannedCost;
            return request(player,dest);
        }
        if (Math.abs(dx)+Math.abs(dz)<1 || Math.abs(dx)+Math.abs(dz)>96-progress.scans)
            return error(player,"剩余扫描预算 "+(96-progress.scans)+"，耗尽可 /dice return");
        routeX=dx;
        routeZ=dz;
        step=current;
        landCost=idle=0;
        scanning=true;
        return 1;
    }
    private void scanTick() {
        ServerPlayer p=server.getPlayerList().getPlayer(owner);
        if (p==null || !p.isAlive() || game.pool().pending()==null) {interrupt();return;}
        int dx=progress.reverse && routeZ!=0?0:Integer.signum(routeX), dz=dx==0?Integer.signum(routeZ):0;
        routeX-=dx;
        routeZ-=dz;
        step=new Chunk(END,step.x()+dx,step.z()+dz);
        queueLoad(step,()->inspectStep(p));
    }
    private void inspectStep(ServerPlayer p) {
        progress.scans++;
        boolean land=false;
        for (int i=0;i<256 && !land;i++)
            land=level().getHeight(Heightmap.Types.WORLD_SURFACE,step.x()*16+i%16,step.z()*16+i/16)>level().getMinY();
        if (land) landCost++;
        if (landCost>game.pool().pending().points() || Math.hypot(step.x(),step.z())<48) {
            scanning=false;
            say("路线超出陆地点数或离开外岛，请重选");
        } else if (routeX==0 && routeZ==0) {
            scanning=false;
            if (land) {
                progress.scannedEnd=step;
                progress.scannedCost=landCost;
                progress.scannedReverse=progress.reverse;
                prepare(p,step);
            }
            else say("终点为虚空，保留点数");
        }
    }

    private boolean movePlayer(ServerPlayer p,ServerLevel world,BlockPos pos) {
        p.stopRiding();
        boolean ok=p.teleportTo(world,pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,Set.of(),p.getYRot(),p.getXRot(),true);
        if (ok) p.fallDistance=0;
        return ok;
    }
    private Scene sceneFor(Chunk dest) {
        return !END.equals(dest.dimension())?Scene.NORMAL:Math.hypot(dest.x(),dest.z())<48?Scene.ISLAND:Scene.OUTER;
    }
    private boolean transfer(Chunk dest,int y) {
        if (dest==null || syncing) return false;
        var group=team().stream().filter(ServerPlayer::isAlive).toList();
        if (group.isEmpty()) return false;
        ServerLevel world=level(dest);
        var spots=floorSites(world,dest,group.size(),y,16);
        List<Long> newPlatform=new ArrayList<>();
        if (spots.isEmpty() && dest.equals(progress.home)) {
            spots=seaSites(dest,group.size());
            if (!spots.isEmpty() && !buildPlatform(world,spots,newPlatform)) return false;
        }
        if (spots.isEmpty()) return false;
        var origins=group.stream().map(ServerPlayer::blockPosition).toList();
        var worlds=group.stream().map(ServerPlayer::level).toList();
        progress.movingFrom=current;
        progress.movingTo=dest;
        if (!save()) {
            progress.movingFrom=progress.movingTo=null;
            removePlatform(world,newPlatform);
            return false;
        }
        syncing=true;
        try {
            for (int i=0;i<group.size();i++) {
                if (movePlayer(group.get(i),world,spots.get(i))) continue;
                for (int j=0;j<i;j++) movePlayer(group.get(j),worlds.get(j),origins.get(j));
                removePlatform(world,newPlatform);
                progress.movingFrom=progress.movingTo=null;
                save();
                return false;
            }
            if (!dest.equals(current)) clearPlatform();
            platform.addAll(newPlatform);
            progress.movingFrom=progress.movingTo=null;
            progress.lastY=origins.getFirst().getY();
            if (game.scene()==Scene.ISLAND && sceneFor(dest)==Scene.OUTER) {
                progress.landing=current;
                progress.landingY=progress.lastY;
            }
            progress.last=current;
            current=dest;
            dodgeRetry=0;
            progress.challenge=0;
            game.transfer(sceneFor(dest),dest,true);
            resetRound();
            save();
            return true;
        } finally { syncing=false; }
    }
    private boolean fallback() {
        if (progress.last!=null && !current.equals(progress.last) && transfer(progress.last,progress.lastY)
                || transfer(progress.home,progress.homeY)) {
            say("已回退至安全区块");
            return true;
        }
        return false;
    }
    private int returnTrip(ServerPlayer p) {
        if (game.scene()==Scene.OUTER && (progress.scans>=96 || checked.size()>=16) && progress.landing!=null) {
            Roll pending=game.pool().pending();
            if (pending==null) return 0;
            Chunk island=progress.landing;
            if (!transfer(island,progress.landingY)) return error(p,"登陆点已失效");
            game.clearOuterRoll();
            save();
            return 1;
        }
        if (!progress.returnAvailable || progress.accident==null || game.pool().charges()!=0 || game.pool().pending()!=null)
            return error(p,"当前没有免费返程机会");
        if (progress.accident.equals(current) || !transfer(progress.accident,progress.accidentY)) return error(p,"事故区块没有安全位置");
        progress.accident=null;
        progress.returnAvailable=false;
        save();
        return 1;
    }
    private int landing(ServerPlayer p) {
        if (game.scene()!=Scene.ISLAND || game.pool().pending()!=null || !onPlatform())
            return error(p,"仅限末地出生平台且没有待结算投掷");
        if (progress.landing!=null && transfer(progress.landing,progress.landingY)) return 1;
        for (int x=5;x>=0;x--) {
            Chunk c=new Chunk(END,x,0);
            if (transfer(c,64)) {
                if (game.canLand()) game.land(c);
                progress.landing=c;
                progress.landingY=p.blockPosition().getY();
                save();
                return 1;
            }
        }
        return error(p,"未找到安全岛面");
    }
    private boolean onPlatform() { return END.equals(current.dimension()) && current.x()==6 && current.z()==0; }
    private int dodge(ServerPlayer p) {
        if (!game.canDodge()) return error(p,"当前不能闪避");
        interrupt();
        if (evade()) return 1;
        for (var member:team()) protection.put(member.getUUID(),60);
        game.dodge(current);
        dodgeRetry=59;
        save();
        say("无安全邻区，保护3秒，保护结束前自动复查");
        return 1;
    }

    private boolean evade() {
        var group=team().stream().filter(ServerPlayer::isAlive).toList();
        if (group.isEmpty()) return false;
        for (int[] dir:DIRECTIONS) {
            Chunk c=new Chunk(END,current.x()+dir[0],current.z()+dir[1]);
            if (!allowed(c)) continue;
            var safe=sites(c,group.size());
            if (safe.isEmpty()) continue;
            boolean retry=!game.canDodge();
            if (!transfer(c,safe.getFirst().getY())) continue;
            if (!retry) game.dodge(c);
            say("紧急闪避！");
            save();
            return true;
        }
        return false;
    }
    // Called only on the logical server, after vanilla has resolved the actual exit.
    public static boolean beforePortal(ServerPlayer player,net.minecraft.world.level.portal.TeleportTransition transition) {
        DiceServer a=active;
        if (a==null || a.syncing || player.isSpectator() || player.level()!=a.level()
                || !player.isAlive() || a.respawning.contains(player.getUUID())) return false;
        ServerLevel world=transition.newLevel();
        BlockPos exit=BlockPos.containing(transition.position());
        boolean gateway=world==a.level() && world.dimension()==Level.END
                && a.current.distance(a.at(exit))>=32 && a.hasGateway();
        if (!gateway && world==a.level()) return false;
        if (world.dimension()!=Level.END && world.dimension()!=Level.NETHER && world.dimension()!=Level.OVERWORLD)
            return false;
        if (!gateway && !a.touchesPortal(player)) return false;
        player.setPortalCooldown();
        if (a.portalDestination!=null || a.throwing!=null && !a.throwing.displayed()) return true;
        if (a.game.pool().pending()!=null || a.target!=null || a.searching || a.scanning || a.loading!=null) {
            error(player,"请先完成当前移动，或明确放弃投掷后再过门");
            return true;
        }
        String dimension=world.dimension()==Level.END?END:world.dimension()==Level.NETHER?NETHER:"minecraft:overworld";
        Chunk dest=new Chunk(dimension,exit.getX()>>4,exit.getZ()>>4);
        List<ServerPlayer> group=a.team();
        if (group.isEmpty() || group.stream().anyMatch(p->!p.isAlive() || p.level()!=a.level())
                || a.floorSites(world,dest,group.size(),exit.getY(),16).isEmpty()) {
            a.say("队伍尚未就绪或出口没有足够安全站位，留在原处");
            return true;
        }
        a.interrupt();
        a.portalDestination=dest;
        a.portalY=exit.getY();
        a.portalTeam=a.ids(group);
        a.portalInitiator=player.getUUID();
        a.portalTransition=transition;
        a.portalTicks=group.size()>1?60:1;
        if (group.size()>1) a.say("3 秒后全队进入 "+dimension+"，可用 /dice cancel 取消");
        return true;
    }

    private boolean touchesPortal(ServerPlayer player) {
        var box=player.getBoundingBox().inflate(0.1);
        for (BlockPos pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ))) {
            if (!at(pos).equals(current)) continue;
            var state=level().getBlockState(pos);
            if (state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL)) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void changed(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (active==null || !(e.getEntity() instanceof ServerPlayer p) || p.isSpectator()) return;
        active.hud.invalidateBorder(p);
        if (active.syncing) return;
        if (p.level()!=active.level()) active.interrupt();
        // settleArrivals restores an unexpected individual transfer on the next tick.
    }
    @SubscribeEvent
    public static void death(LivingDeathEvent e) {
        if (active==null || e.getEntity().level()!=active.level()) return;
        var a=active;
        if (e.getEntity() instanceof ServerPlayer p && !p.isSpectator()) {
            a.interrupt();
            a.stats(p)[4]++;
            a.progress.challenge=0;
            a.respawning.add(p.getUUID());
            if (a.team().stream().noneMatch(t->t!=p && t.isAlive())) {
                a.progress.accident=a.current;
                a.progress.returnAvailable=false;
                a.progress.accidentY=p.blockPosition().getY();
            }
            a.save();
        } else if (e.getEntity() instanceof EnderDragon) {
            a.game.dragonKilled();
            a.say("末影龙已被击败！使用 /dice stats 查看个人统计");
            a.titles();
            a.save();
        } else if (e.getEntity() instanceof Enemy && e.getSource().getEntity() instanceof ServerPlayer p && !p.isSpectator()) {
            a.award(p,e.getEntity() instanceof Enderman?Action.ENDERMAN:Action.HOSTILE,"");
        }
    }
    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if (active!=null && e.getEntity() instanceof ServerPlayer p && !p.isSpectator()) {
            active.hud.remove(p);
            DieItem.issue(p);
            active.respawning.add(p.getUUID());
        }
    }
    @SubscribeEvent
    public static void damage(LivingIncomingDamageEvent e) {
        if (active==null) return;
        if (active.protection.containsKey(e.getEntity().getUUID())
                || e.getSource().getEntity() instanceof ServerPlayer p && active.protection.containsKey(p.getUUID()))
            e.setCanceled(true);
    }
    @SubscribeEvent
    public static void attack(AttackEntityEvent e) {
        if (outside(e.getEntity(),e.getTarget().blockPosition()) ||
                active!=null && active.protection.containsKey(e.getEntity().getUUID())) e.setCanceled(true);
    }
    @SubscribeEvent
    public static void crystal(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent e) {
        if (active!=null && e.getLevel()==active.level() && e.getEntity() instanceof EndCrystal crystal
                && crystal.getRemovalReason()==net.minecraft.world.entity.Entity.RemovalReason.KILLED) {
            int before = active.game.pool().charges();
            active.game.crystalDestroyed();
            if (active.game.pool().charges() > before) active.reportRecovery("摧毁末地水晶 +1次");
        }
    }
    @SubscribeEvent
    public static void advancement(net.neoforged.neoforge.event.entity.player.AdvancementEvent.AdvancementEarnEvent e) {
        if (active!=null && e.getEntity() instanceof ServerPlayer p && !p.isSpectator()
                && e.getAdvancement().value().display().isPresent())
            active.award(p,Action.ADVANCEMENT,e.getAdvancement().id().toString());
    }
    @SubscribeEvent
    public static void pickup(net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre event) {
        if (outside(event.getPlayer(),event.getItemEntity().blockPosition()))
            event.setCanPickup(net.minecraft.util.TriState.FALSE);
    }
    @SubscribeEvent
    public static void pearl(net.neoforged.neoforge.event.entity.EntityTeleportEvent.EnderPearl event) {
        net.minecraft.world.entity.Entity entity=event.getEntity();
        if (entity instanceof ServerPlayer p && outside(p,BlockPos.containing(
                event.getTargetX(),event.getTargetY(),event.getTargetZ()))) event.setCanceled(true);
    }
    @SubscribeEvent
    public static void interactEntity(PlayerInteractEvent.EntityInteract e) {
        if (outside(e.getEntity(),e.getTarget().blockPosition())) e.setCanceled(true);
    }
    @SubscribeEvent
    public static void join(PlayerEvent.PlayerLoggedInEvent e) {
        if (active!=null && e.getEntity() instanceof ServerPlayer p && !p.isSpectator()) {
            DieItem.issue(p);
            if (active.target!=null || active.portalDestination!=null || active.loading!=null) active.interrupt();
        }
    }
    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerLoggedOutEvent e) {
        if (active!=null && e.getEntity() instanceof ServerPlayer p) active.hud.remove(p);
        if (active==null || e.getEntity().isSpectator()) return;
        if (Objects.equals(active.owner,e.getEntity().getUUID()) || active.target!=null || active.portalDestination!=null)
            active.interrupt();
        active.save();
    }
    private void titles() {
        var players=team();
        for (int column:new int[]{2,5,0}) {
            int high=players.stream().mapToInt(p->stats(p)[column]).max().orElse(0);
            if (high==0) continue;
            String title=switch(column) {
                case 2 -> "赌神 · 豪赌获胜";
                case 5 -> "团队支柱 · 减免秒数";
                default -> "领航员 · 投掷次数";
            };
            var names=players.stream().filter(p->stats(p)[column]==high)
                    .map(p->p.getName().getString()).toList();
            say(title+" "+high+"  "+String.join("、",names));
        }
    }
    private boolean hasGateway() {
        if (!game.defeated()) return false;
        for (BlockPos pos:level().getChunk(current.x(),current.z()).getBlockEntitiesPos())
            if (level().getBlockState(pos).is(Blocks.END_GATEWAY)) return true;
        return false;
    }
    private void award(ServerPlayer p,Action action,String id) {
        Pool before=game.pool();
        game.action(action,id);
        Pool after=game.pool();
        boolean granted = after.charges() > before.charges();
        int saved = granted ? before.remaining(game.rules()) : after.discount() - before.discount();
        if (saved <= 0) return;
        stats(p)[5] += saved / 20;
        reportRecovery(action.label + " −" + ChallengeHud.seconds(saved) + (granted ? " · +1次" : ""));
    }
}
