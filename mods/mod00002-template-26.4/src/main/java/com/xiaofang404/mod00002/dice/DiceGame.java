package com.xiaofang404.mod00002.dice;

import java.util.*;
import java.util.random.RandomGenerator;

/** One instance per challenge. Mutate on the server thread only. */
public final class DiceGame {
    public enum Stage {
        START(0,1,6,90,3), IRON(8,1,6,90,3), DIAMOND(20,2,8,75,4),
        NETHER(35,3,10,60,4), EYE(50,4,12,45,5);
        final int threshold;
        public final Rules rules;
        Stage(int threshold, int min, int max, int seconds, int capacity) {
            this.threshold = threshold;
            rules = new Rules(min, max, seconds * 20, capacity);
        }
    }
    public enum Scene { NORMAL, ISLAND, OUTER }
    public enum Bet { NONE, WON, LOST }
    public enum Event { NONE, SUPPLY, CHALLENGE, CHOICE }
    public enum Action {
        TEN_STONES("挖天然石头",5), TREE("砍完天然树",10), HOSTILE("击杀其他敌怪",10),
        ENDERMAN("击杀末影人",20), BIOME("发现新群系",30), ADVANCEMENT("获得新进度",60);
        final String label;
        final int ticks;
        Action(String label, int seconds) { this.label = label; ticks = seconds * 20; }
    }
    public record Rules(int min, int max, int ticks, int capacity) {}
    public record Chunk(String dimension, int x, int z) {
        public Chunk { Objects.requireNonNull(dimension); }
        public long distance(Chunk other) {
            if (!dimension.equals(other.dimension)) return Long.MAX_VALUE;
            return Math.abs((long)x-other.x) + Math.abs((long)z-other.z);
        }
    }
    public record Roll(long id, int original, Bet bet) {
        public int points() {
            return switch (bet) {
                case NONE -> original;
                case WON -> original * 2;
                case LOST -> 1;
            };
        }
    }
    public record Reward(Event event, int logs, boolean bonusCharge, boolean fortressHint) {}
    public record Pool(int charges, int elapsed, int discount, Roll pending) {
        int remaining(Rules rules) { return rules.ticks - elapsed - discount; }
    }
    public record Save(Stage stage, Scene scene, Map<Scene,Pool> pools, long serial,
                       int moves, int betLock, boolean skip, boolean wood, boolean supplies,
                       int netherVisits, Set<Chunk> visited, Set<String> discoveries,
                       boolean landed, boolean dragonDead, int dodgeTicks) {
        public Save {
            pools = Map.copyOf(pools);
            visited = Set.copyOf(visited);
            discoveries = Set.copyOf(discoveries);
        }
    }

    private static final Rules MAIN = new Rules(1,6,400,5);
    private static final Rules OUTER = new Rules(10,30,400,5);
    private final EnumMap<Scene,Pool> pools = new EnumMap<>(Scene.class);
    private final Set<Chunk> visited = new HashSet<>();
    private final Set<String> discoveries = new HashSet<>();
    private Stage stage = Stage.START;
    private Scene scene = Scene.NORMAL;
    private long serial;
    private int moves, betLock, netherVisits, dodgeTicks;
    private boolean skip, wood, supplies, landed, dragonDead;
    private int fineTicks = -1;

    public DiceGame(Chunk spawn) {
        for (Scene s : Scene.values()) pools.put(s, new Pool(3,0,0,null));
        visited.add(spawn);
    }

    public DiceGame(Save data) {
        stage = data.stage;
        scene = data.scene;
        pools.putAll(data.pools);
        serial = data.serial;
        moves = data.moves;
        betLock = data.betLock;
        skip = data.skip;
        wood = data.wood;
        supplies = data.supplies;
        netherVisits = data.netherVisits;
        visited.addAll(data.visited);
        discoveries.addAll(data.discoveries);
        landed = data.landed;
        dragonDead = data.dragonDead;
        dodgeTicks = data.dodgeTicks;
    }

    public Save save() {
        return new Save(stage,scene,pools,serial,moves,betLock,skip,wood,supplies,
                netherVisits,visited,discoveries,landed,dragonDead,dodgeTicks);
    }

    public Scene scene() { return scene; }
    public Stage stage() { return stage; }
    public Pool pool() { return pools.get(scene); }
    public int betLock() { return betLock; }
    public int fineTicks() { return fineTicks; }
    void restoreFine(int ticks) {
        if (scene==Scene.NORMAL && pool().pending==null && ticks>=0)
            fineTicks=Math.min(300,ticks);
    }
    public int dodgeTicks() { return dodgeTicks; }
    public Rules rules() {
        return switch (scene) {
            case NORMAL -> stage.rules;
            case ISLAND -> MAIN;
            case OUTER -> OUTER;
        };
    }

    // Call only while at least one participant is online.
    public void tick() {
        if (dodgeTicks > 0) dodgeTicks--;
        if (fineTicks >= 0) {
            fineTicks = Math.min(300, fineTicks + 1);
            return;
        }
        Pool p = pool();
        if (p.charges < rules().capacity) advance(1,0);
    }

    private void advance(int ticks, int discount) {
        Pool p = pool();
        if (ticks + discount >= p.remaining(rules())) {
            grant();
        } else {
            pools.put(scene,new Pool(p.charges,p.elapsed+ticks,p.discount+discount,p.pending));
        }
    }

    public boolean eventCharge() {
        if (scene != Scene.NORMAL || pool().charges >= rules().capacity) return false;
        Pool p = pool();
        boolean full = p.charges + 1 == rules().capacity;
        pools.put(scene,new Pool(p.charges+1,full?0:p.elapsed,full?0:p.discount,p.pending));
        return true;
    }

    private boolean grant() {
        Pool p = pool();
        int cap = rules().capacity;
        if (p.charges >= cap) return false;
        pools.put(scene,new Pool(p.charges+1,0,0,p.pending));
        return true;
    }

    public void milestone(Stage next) {
        if (next.ordinal() <= stage.ordinal()) return;
        Pool p = pools.get(Scene.NORMAL);
        int before = stage.rules.ticks, after = next.rules.ticks;
        pools.put(Scene.NORMAL,new Pool(p.charges,p.elapsed*after/before,
                p.discount*after/before,p.pending));
        stage = next;
    }

    // Caller verifies natural origin and direct kills. IDs must be registry keys.
    public void action(Action action, String key) {
        if (action == Action.BIOME || action == Action.ADVANCEMENT) {
            if (!discoveries.add(action.name()+"/"+Objects.requireNonNull(key))) return;
        }
        if (scene != Scene.NORMAL || fineTicks >= 0 || pool().charges >= rules().capacity) return;
        advance(0,Math.min(action.ticks,rules().ticks/2-pool().discount));
    }

    public void acquired(boolean timber, boolean food) {
        wood |= timber;
        if (moves > 0 && moves <= 3) supplies |= timber || food;
    }

    private void pending(Roll result, int cost) {
        Pool p = pool();
        pools.put(scene,new Pool(p.charges-cost,p.elapsed,p.discount,result));
    }

    Roll settleRoll(int n) {
        if (pool().pending != null || n < rules().min || n > rules().max)
            throw new IllegalArgumentException("Invalid die result");
        if (fineTicks >= 0 || pool().charges == 0) throw new IllegalStateException();
        Roll result = new Roll(++serial,n,Bet.NONE);
        pending(result,1);
        return result;
    }

    public boolean canBet() {
        Roll r = pool().pending;
        return scene == Scene.NORMAL && r != null && r.original >= 3
                && r.bet == Bet.NONE && betLock == 0;
    }

    public Roll bet(long id, RandomGenerator random) {
        Roll r = pool().pending;
        if (!canBet() || r.id != id) throw new IllegalStateException();
        Roll result = new Roll(id,r.original,random.nextBoolean() ? Bet.WON : Bet.LOST);
        betLock = 2;
        pending(result,0);
        return result;
    }

    void clearOuterRoll() {
        Pool p=pools.get(Scene.OUTER);
        pools.put(Scene.OUTER,new Pool(p.charges,p.elapsed,p.discount,null));
    }
    public void abandon(long id) {
        if (pool().pending == null || pool().pending.id != id) throw new IllegalStateException();
        pending(null,0);
    }

    // Only after a verified team transfer. For OUTER, validate land cost during scanning.
    public Reward finish(Roll expected, Chunk destination, boolean rescue, RandomGenerator random) {
        if (expected == null || !expected.equals(pool().pending)) throw new IllegalStateException();
        boolean fresh = visited.add(destination);
        pending(null,0);
        if (rescue || scene != Scene.NORMAL) return new Reward(Event.NONE,0,false,false);
        moves++;
        for (Stage s : Stage.values()) if (moves >= s.threshold) milestone(s);
        if (expected.bet == Bet.NONE && betLock > 0) betLock--;
        boolean hint = false;
        if (fresh && destination.dimension.equals("minecraft:the_nether")) {
            hint = ++netherVisits % 10 == 5;
        }
        Event event = Event.NONE;
        if (skip) skip = false;
        else if (fresh) {
            int n = random.nextInt(100);
            event = n < 60 ? Event.NONE : n < 75 ? Event.SUPPLY :
                    n < 80 ? Event.CHALLENGE : Event.CHOICE;
            skip = event != Event.NONE;
        }
        return new Reward(event,moves == 3 && !wood ? 3 : 0,
                moves == 3 && !supplies && eventCharge(),hint);
    }

    public void transfer(Scene target, Chunk destination, boolean forced) {
        if (!forced && pool().pending != null) throw new IllegalStateException();
        fineTicks = -1;
        scene = target;
        visited.add(destination);
        if (destination.dimension.equals("minecraft:the_nether")) milestone(Stage.NETHER);
    }

    public void startFine() {
        if (scene != Scene.NORMAL || pool().pending != null || fineTicks >= 0)
            throw new IllegalStateException();
        fineTicks = 0;
    }
    public void stopFine() { fineTicks = -1; }
    public void finishFine(Chunk from, Chunk to, boolean stillInside) {
        if (fineTicks != 300 || from.distance(to) != 1) throw new IllegalStateException();
        fineTicks = stillInside ? 0 : -1;
        visited.add(to);
    }
    public void crystalDestroyed() {
        if (scene == Scene.ISLAND && !dragonDead && pool().charges < rules().capacity) {
            Pool p = pool();
            boolean full = p.charges+1 == rules().capacity;
            pools.put(scene,new Pool(p.charges+1,full?0:p.elapsed,full?0:p.discount,p.pending));
        }
    }
    public boolean defeated() { return dragonDead; }
    public void dragonKilled() { dragonDead = true; }
    public boolean canDodge() { return scene == Scene.ISLAND && !dragonDead && dodgeTicks == 0; }
    public void dodge(Chunk safeOrCurrent) {
        if (!canDodge()) throw new IllegalStateException();
        dodgeTicks = 900;
        visited.add(safeOrCurrent);
    }
    public boolean canLand() { return scene == Scene.ISLAND && !landed; }
    public void land(Chunk destination) {
        if (!canLand()) throw new IllegalStateException();
        landed = true;
        visited.add(destination);
    }
}
