# 僵尸随身带门

Minecraft Java 版 26.4 · NeoForge · 模组 ID `mod00001`

普通成年僵尸能把木门当盾牌。正面射箭会被关着的门挡住，试试绕到侧面，或者靠近后**右键点击门板或僵尸**开关门，趁门打开时攻击。

## 玩法

- **找门**　副手空着的普通成年僵尸在自然生成或用刷怪蛋生成时，有 20% 的概率自带橡木门。没有门的僵尸会在 8 格内找掉落的木门，或拆走关着的木门。关闭 `mobGriefing` 可禁止捡门和拆门。
- **近战**　僵尸会先打开门，再猛地关门。门板能把旁边的僵尸一起扫开，试试把它们引到一块。
- **远程**　后方有骷髅瞄准同一方向拉弓时，持门僵尸会短暂开门。这个空档也能用来反击。

## 开发资料

- [门的装备、开关与战斗](src/main/java/com/xiaofang404/mod00001/DoorCombat.java)
- [寻门与拾取](src/main/java/com/xiaofang404/mod00001/FindDoorGoal.java)
- [原始创意与扩展草案](僵尸随身带门.md)（含尚未实现的玩法）
- [仓库搭建与开发指南](../../docs/模组仓库搭建与开发指南.md)

Mapping Names:
============
By default, the MDK is configured to use the official mapping names from Mojang for methods and fields 
in the Minecraft codebase. These names are covered by a specific license. All modders should be aware of this
license. For the latest license text, refer to the mapping file itself, or the reference copy here:
https://github.com/NeoForged/NeoForm/blob/main/Mojang.md

Additional Resources: 
==========
Community Documentation: https://docs.neoforged.net/  
NeoForged Discord: https://discord.neoforged.net/
