# 弹幕传送门（Danmaku Portal）

Minecraft 26.4 的 NeoForge 客户端模组。弹幕程序通过 HTTP 推送消息，玩家周围会出现带头像、昵称和聊天气泡的方块精灵。只有接收消息的客户端能看到，精灵不写入存档。

模组 ID 为 `danmakuportal`。

## 开始使用

1. 开发环境使用 Java 25，在本目录运行 `.\gradlew.bat build` 和 `.\gradlew.bat runClient`。首次验证请创建独立测试存档。
2. 从模组列表打开「弹幕传送门」的配置，或进入世界后按 **K**。快捷键可在控制设置的杂项分类中修改。
3. 默认监听 `127.0.0.1:18080`，首次启动自动生成令牌。修改端口、访问范围或令牌后点「保存并应用」，检查服务状态。在游戏目录的 `config/danmakuportal.properties` 中保存设置，请勿分享此文件。
4. 在世界里点击「测试弹幕」新增一只精灵，或点「测试 6 只」一次预览六位观众。24 组本地像素头像和昵称轮换使用，无需联网。预览与真实弹幕共用 24 只的上限，满员时会替换最久没发言的精灵。两个按钮都会返回游戏，未保存的设置不会生效。
5. 复制地址和令牌供弹幕程序使用。跨设备连接时，关闭「仅允许本机访问」后保存，地址中的 `127.0.0.1` 需换成运行 MC 的电脑的局域网 IPv4。此模式监听所有 IPv4 网卡，强制验证令牌。HTTP 未加密，请仅在可信网络中使用。

## 接口

两个接口默认都需要请求头 `Authorization: Bearer <复制的令牌>`。仅本机模式下可在设置里关闭验证。请从弹幕程序直接请求，服务会拒绝携带 `Origin` 的请求。

### 查询状态

`GET http://127.0.0.1:18080/api/status`

```json
{"success":true,"inWorld":true,"active":1,"queued":0,"receivedToday":3}
```

依次表示请求成功、已进入世界、活跃精灵数、排队消息数和本次启动以来当天接收的弹幕数。主菜单可查询状态，进入世界后再推送弹幕。

### 推送单条弹幕

`POST http://127.0.0.1:18080/api/danmaku`，请求头使用 `Content-Type: application/json; charset=utf-8`。下列请求可直接展示默认表情。

```json
{
  "userId": "123456789",
  "nickname": "小方",
  "avatar": "",
  "content": "主播看这里！"
}
```

| 字段 | 格式 |
| --- | --- |
| `userId` | 必填字符串，最长 128 个字符。同一 ID 复用精灵，多平台可加平台前缀 |
| `nickname` | 必填字符串，最长 40 个字符。较长昵称会按显示宽度截短 |
| `content` | 必填单行字符串，最长 200 个字符，不支持控制字符和 § 格式码 |
| `avatar` | 可选，最长 2048 个字符。省略、空字符串或 null 会沿用该精灵已有头像 |

头像使用公网 HTTPS 直链，端口 443，不跟随重定向。支持 PNG 和 JPEG，最大 2 MiB，宽高均不超过 2048 像素。图片会居中裁剪为 128×128，按 URL 缓存到游戏目录的 `danmakuportal-cache/`，最多保留 256 张磁盘图片。若头像改变，建议更新 URL。下载失败或格式不支持时显示默认表情。

成功入队返回 HTTP 200 和 `{"success":true,"message":"弹幕已接收"}`。切换世界或重新监听会清空等待队列。游戏暂停时暂停消费。

| 状态码 | 处理建议 |
| --- | --- |
| 400 / 415 | 检查 JSON、字段类型、长度和 Content-Type |
| 401 / 403 | 检查 Bearer 令牌和 Origin 请求头 |
| 404 / 405 | 检查路径和 HTTP 方法 |
| 413 | 请求体上限 16 KiB |
| 429 | 每秒最多接收 100 条，队列容量 256 条。请降低推送频率 |
| 503 | 等待进入世界后再推送 |

## 游戏内核对

第一人称下平视前方，按 K 选择「测试 6 只」。发言精灵会飞向左右前方各三个位置，给准星留出空间。小幅转头不会带动整群精灵。水平转向达到 60° 并持续看向新方向时，它们会各自等待约 0.5～1.5 秒再陆续飞过来。抬头和低头只会小幅改变高度。身体面向玩家，昵称和气泡朝向镜头。

气泡结束后，精灵会在侧后方游荡，部分精灵会绕行或在方块上方停留。再次发言时会飞回前排。前排满员时，最早发言的一只提前收起气泡并让位。空间不足时精灵会尝试靠近、换位或暂时隐藏。

按默认键 F5 切换视角。第三人称背视时精灵分列玩家两侧。切到第三人称正面时自动进入合影模式，所有活跃精灵向玩家两侧靠拢、转向镜头，浮动幅度减小。发言不会改变合影站位，气泡和精灵存活计时照常继续。切回第一人称后恢复发言和游荡行为。

依次发送相同和不同的 `userId`，确认前者更新气泡、后者新增精灵。短消息约 8 秒后隐藏，长消息分三行翻页。精灵约 30 秒没有新消息会离开，超过 24 只时最久没发言的精灵先离开。切换世界会清空精灵。

<details>
<summary>NeoForge 模板原始说明</summary>

Installation information
-------

This template repository can be directly cloned to get you started with a new
mod. Simply create a new repository cloned from this one, by following the
instructions provided by [GitHub](https://docs.github.com/en/repositories/creating-and-managing-repositories/creating-a-repository-from-a-template).

Once you have your clone, simply open the repository in the IDE of your choice. The usual recommendation for an IDE is either IntelliJ IDEA or Eclipse.

If at any point you are missing libraries in your IDE, or you've run into problems you can
run `gradlew --refresh-dependencies` to refresh the local cache. `gradlew clean` to reset everything 
{this does not affect your code} and then start the process again.

Mapping Names:
------------
By default, the MDK is configured to use the official mapping names from Mojang for methods and fields 
in the Minecraft codebase. These names are covered by a specific license. All modders should be aware of this
license. For the latest license text, refer to the mapping file itself, or the reference copy here:
https://github.com/NeoForged/NeoForm/blob/main/Mojang.md

Additional Resources: 
----------
Community Documentation: https://docs.neoforged.net/  
NeoForged Discord: https://discord.neoforged.net/

</details>
