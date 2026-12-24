# XC 订阅分类巡检报告（电影分类 → 详情 → 取流）

- 订阅地址：`https://fastly.jsdelivr.net/gh/yoursmile66/TVBox@main/XC.json`
- 巡检环境：release 1.0.134（巡检器修正后的构建），真机 192.168.1.37（局域网直连、无代理），2026-12-25 00:36
- 巡检范围：该订阅 101 个视频源中的 **85 个采集类站点**（已排除网盘/听书/音乐/体育/弹幕/壁纸/推送/直播等非采集站）
- 判定链路：**站点自有分类（优先「电影」）→ 分类列表首条 → 详情（只看本站，不做跨源合并）→ 首集取流**
- 判定口径：只有拿到**真实媒体地址**（`.m3u8/.mp4/.mpd/.flv/.ts/.mkv` 等）才算「可用」；网页地址、占位 id、磁力链、空结果一律算「不可用」
- 结果：**可用 32 / 不可用 53**

> 说明：本次全部走各站点自己的「电影/分类」入口抓取，**没有使用「热播」这类豆瓣抓取位**作为判定依据——那类首页推荐只反映豆瓣榜单，不反映站点采集能力。

## 一、爬虫类型说明

本次 85 站全部是 **jar 爬虫**（catvod 兼容的 Java 爬虫类，从订阅声明的 `Yoursmile.jar` 中加载），
报告里写作 `jar/csp_Xxx`：`jar` = 打包方式，`csp_Xxx` = jar 内实现的爬虫类名。

| 标签 | 含义 | 本次占比 |
| --- | --- | --- |
| `jar/csp_Xxx` | Java 爬虫类（catvod Spider 接口），从订阅 `spider` 指向的 jar 加载 | 85 / 85 |
| `js/xxx.js` | JS 爬虫（Rhino 解释执行） | 0 |
| `http(MacCMS)` | 纯 MacCMS JSON 接口，无爬虫代码 | 0 |

所以下文每一行的「错误」都是 **jar 内该爬虫的接口调用** 在哪一步断掉，而不是播放器解码问题。

## 二、结果概览

| 失败环节 | 站点数 | 具体表现 | 说明 |
| --- | --- | --- | --- |
| 分类 | 20 | 分类接口超时 12 + 分类为空 8 | 爬虫的分类接口没响应或返回空，进不去任何分类页 |
| 列表 | 9 | 分类列表超时 2 + 分类下无条目 7 | 分类能列出，但拉不到内容 |
| 详情 | 11 | 主线路获取失败 7 + 详情超时 3 + 无播放线路 1 | 影片详情页拿不到 |
| 取流 | 13 | playerContent 未返回地址 7 + 返回网页 4 + 磁力链 2 | 详情有线路，但起播时拿不到可播地址 |

## 三、不可用站点清单（53）

按失败环节排序，`分类`/`详情` 列是当时巡检命中的分类与片名。

| 站点 | 爬虫 | 分类 | 失败环节 | 详情 |
| --- | --- | --- | --- | --- |
| 💘360 | jar/csp_SP360 | - | 分类 | 分类接口超时 |
| 🐱新帆动漫 | jar/csp_DMxifanAmns | TV动漫 | 列表 | 分类列表超时 |
| 🐶酷狗 | jar/csp_Kugou | 热门榜 | 取流 | playerContent 未返回地址（flag=MP3, id=kugou-mp3_10C0D0817AD89B5A77168AFD6E4917B6_968210_32113016） |
| 🐱魔都动漫 | jar/csp_DMmoduAmns | 动漫电影 | 列表 | 分类列表超时 |
| 🎬豪堪短剧 | jar/csp_HHkkAmns | 热播剧 | 详情 | 主线路获取失败，请稍后重试或切换线路（卫生所来了个董事长） |
| 🎬围观短剧 | jar/csp_WgdjAmns | 真人剧 | 列表 | 分类下无条目 |
| ⚡Youtube | jar/csp_Youtube | 电影 | 列表 | 分类下无条目 |
| ⛅热播 | jar/csp_TTian | 电影 | 取流 | playerContent 未返回地址（flag=线路二 (点击换线), id=NBY-XMYAESa145467f267acb0ccd4f5a81e8bae505029fc26403051c9fdbe368cab46d5240de7306292c8e993a85a7a7fb84） |
| 🎬拜拜短剧 | jar/csp_BddjAmns | 新剧 | 详情 | 主线路获取失败，请稍后重试或切换线路（保姆的警告） |
| 🐯虎斑 | jar/csp_kongbai | 小虎斑风 | 详情 | 详情超时（疯了！我女友是女性主义者） |
| 🎬喵喵短剧 | jar/csp_QmdjAmns | 奔跑吧推荐 | 详情 | 主线路获取失败，请稍后重试或切换线路（凰宫梦） |
| 🅱️相声小品 | jar/csp_Bili | - | 分类 | 分类为空 |
| 🎬盒马短剧 | jar/csp_HemaAmns | 古装 | 列表 | 分类下无条目 |
| 🍊柚子 | jar/csp_AppV7Amns | 电影 | 取流 | playerContent 未返回地址（flag=独家KF1, id=co_vgn27zd6xi4age3oeuvw6aip） |
| 🧲新6V | jar/csp_New6v | 喜剧片 | 取流 | 磁力链，需 BT/网盘客户端解析（magnet:?xt=urn:btih:de72c81ca1493591420687df33cbe6b3905a62ef&dn=%E5%85%8B%E9%87%） |
| 🐱冬瓜动漫 | jar/csp_DMxiguaAmns | 国漫 | 详情 | 主线路获取失败，请稍后重试或切换线路（一人之下（异人） 第1季【日语】） |
| 🔥短剧推荐 | jar/csp_HgdhAmns | 混合剧 | 列表 | 分类下无条目 |
| ⭐️剧透社 | jar/csp_Star2 | 国 剧 | 详情 | 详情超时（明日乐园） |
| 🔥经典推荐 | jar/csp_XxxgAmns | 电影 | 列表 | 分类下无条目 |
| 🧲电影港 | jar/csp_Dygang | 最新电影 | 取流 | 磁力链，需 BT/网盘客户端解析（magnet:?xt=urn:btih:676f087b890c82f873bdc035ce5a0aa1881b5cb4&dn=%E7%94%9F%E4%B8%） |
| ⭐韩剧 | jar/csp_HxqAmns | 电影 | 详情 | 主线路获取失败，请稍后重试或切换线路（#活着） |
| 📦零零七 | jar/csp_AppV7Amns | 电影 | 详情 | 主线路获取失败，请稍后重试或切换线路（亲妈装穷养我，却把室友宠成公主） |
| 📦蒙太奇 | jar/csp_AppV7Amns | 电影 | 取流 | playerContent 未返回地址（flag=专线R, id=co_vgn27zd6xi4age3oeuvw6aip） |
| ️4️⃣4k指南 | jar/csp_FourKZN | 电影 | 取流 | playerContent 未返回地址（flag=夸克原畫#01, id=c947130e9650+33e247d7daf84623bb6d83d3070ff075_bec2283541459f012fe22b8426191544+哈利波特与阿兹卡班的囚徒+[SGNB-18） |
| 🎬短剧 | jar/csp_HgggAmns | 混合剧 | 列表 | 分类下无条目 |
| 🔥下饭推荐 | jar/csp_XfdhAmns | 影视解说 | 取流 | playerContent 返回非媒体地址，需解析接口嗅探（tvbox-play://eyJ1IjoiaHR0cDovLzEyNy4wLjAuMToyNjI2L3AvZDkwMjJmMzg3OWNjNjgzMDJlYTk2NDhiN2NmMWYyMDciLCJ） |
| 🍉瓜子 | jar/csp_GuaziAmns | 电影 | 详情 | 详情无播放线路（三人成绊） |
| 👩‍🌾农民 | jar/csp_XYQHiker | 电影 | 取流 | playerContent 返回非媒体地址，需解析接口嗅探（tvbox-play://eyJ1IjoiaHR0cHM6Ly92aXAud3dnei5jbjo1MjAwL3ZvZC1wbGF5LWlkLTEzMzM2MS1zcmMtMS1udW0tMS5odG1） |
| 🐱牛来动漫 | jar/csp_DMoxAmns | 日漫 | 取流 | playerContent 返回非媒体地址，需解析接口嗅探（https://v16-dola.dola.com/1dd4e7615f76573003b5e728f578e43d/6b2e7348/video/tos/alisg/tos-alisg-v-0051） |
| ❀花卷 | jar/csp_HuaJuan | 电影 | 详情 | 详情超时（拜见岳父大人4） |
| 🔍Tg豆瓣┃本接口免费-🈲贩卖 | jar/csp_TgYunDouBanPan | 选电影 | 详情 | 主线路获取失败，请稍后重试或切换线路（以他人之名） |
| 🅰橘汁 | jar/csp_AppDrama | - | 分类 | 分类为空 |
| 🏭厂长 | jar/csp_CzzyAmns | 豆瓣电影Top250 | 取流 | playerContent 返回非媒体地址，需解析接口嗅探（tvbox-play://eyJ1IjoiaHR0cHM6Ly9jenp5LnRvcC92X3BsYXkvYlhaZk9EUTVMVzV0WHpFPS5odG1sIiwiaCI6eyJVc2VyLUF） |
| 🅿SeedHub | jar/csp_SeedHub | 电影 | 取流 | playerContent 未返回地址（flag=磁力, id=/movies/138330/） |
| 👽玩偶 | jar/csp_Wogg | - | 分类 | 分类接口超时 |
| ⭐荐片 | jar/csp_JPianAmns | - | 分类 | 分类接口超时 |
| 🍿橘汁 | jar/csp_AppPtbAmns | - | 分类 | 分类接口超时 |
| ✂️荐片 | jar/csp_Jianpian | - | 分类 | 分类为空 |
| 🚌动漫巴士 | jar/csp_XBPQ | 电影 | 列表 | 分类下无条目 |
| 🏃‍♂️‍➡️追剧 | jar/csp_AppV7Amns | 电影 | 取流 | playerContent 未返回地址（flag=专线2, id=NBY-XMYAES92a1754d36d7621d9ac79ce76c9996a7f754f895940a095578b81b081bc9b247a194b1a24fe6c85f3ddc60ffcc） |
| 🧸木偶 | jar/csp_kongbai | - | 分类 | 分类接口超时 |
| 🐱贝斯动漫 | jar/csp_DMbusAmns | - | 分类 | 分类为空 |
| 🧲美剧迷 | jar/csp_MeijuMi | - | 分类 | 分类接口超时 |
| 📀pansou\|fish | jar/csp_PanSouFish | - | 分类 | 分类为空 |
| 0️⃣歌 | jar/csp_kongbai | - | 分类 | 分类接口超时 |
| 🅿七味 | jar/csp_Qiwei | - | 分类 | 分类接口超时 |
| 🎁面包 | jar/csp_XBPQ | - | 分类 | 分类接口超时 |
| 🌟多多 | jar/csp_kongbai | - | 分类 | 分类接口超时 |
| ⚡闪电 | jar/csp_kongbai | - | 分类 | 分类为空 |
| 🅿TgYunPan\|本地 | jar/csp_TgYunPanLocal | - | 分类 | 分类为空 |
| 🦆光鸭社区 | jar/csp_光鸭社区 | - | 分类 | 分类为空 |
| 🖍︎蜡笔 | jar/csp_kongbai | - | 分类 | 分类接口超时 |
| 🥇金牌 | jar/csp_Jpys | - | 分类 | 分类接口超时 |

## 四、按原因归类

### 分类接口超时（12 站）

- 站点：💘360、👽玩偶、⭐荐片、🍿橘汁、🧸木偶、🧲美剧迷、0️⃣歌、🅿七味、🎁面包、🌟多多、🖍︎蜡笔、🥇金牌
- 错误：分类接口本身没响应：站点已下线、域名被墙/失效，或该 jar 依赖的外部接口变了

### 分类为空（8 站）

- 站点：🅱️相声小品、🅰橘汁、✂️荐片、🐱贝斯动漫、📀pansou|fish、⚡闪电、🅿TgYunPan|本地、🦆光鸭社区
- 错误：接口有响应但不返回分类：站点关停、接口改成需要签名/Cookie，或该 jar 的站点配置失效

### 分类列表超时（2 站）

- 站点：🐱新帆动漫、🐱魔都动漫
- 错误：分类接口能用，但取分类内容超时：内容接口慢或被限流

### 分类下无条目（7 站）

- 站点：🎬围观短剧、⚡Youtube、🎬盒马短剧、🔥短剧推荐、🔥经典推荐、🎬短剧、🚌动漫巴士
- 错误：分类能取到，但该分类下没有影片：内容库被清空、需要登录/会员、或分类 id 与接口不匹配

### 主线路获取失败（7 站）

- 站点：🎬豪堪短剧、🎬拜拜短剧、🎬喵喵短剧、🐱冬瓜动漫、⭐韩剧、📦零零七、🔍Tg豆瓣┃本接口免费-🈲贩卖
- 错误：详情请求失败：详情页 404/需 Cookie/接口改版

### 详情超时（3 站）

- 站点：🐯虎斑、⭐️剧透社、❀花卷
- 错误：详情接口在 15s 内没返回

### 详情无播放线路（1 站）

- 站点：🍉瓜子
- 错误：详情能拿到，但 vod_play_from/vod_play_url 为空：片源被下架或改由解析接口二次获取

### playerContent 未返回地址（7 站）

- 站点：🐶酷狗、⛅热播、🍊柚子、📦蒙太奇、️4️⃣4k指南、🅿SeedHub、🏃‍♂️‍➡️追剧
- 错误：详情里只有占位 id，起播时 playerContent(flag,id) 返回空：该线路需会员/失效/需额外参数

### 返回网页地址（需解析嗅探）（4 站）

- 站点：🔥下饭推荐、👩‍🌾农民、🐱牛来动漫、🏭厂长
- 错误：playerContent 返回的是网页或播放页，需要解析接口嗅探才能出媒体地址，本次未做嗅探验证

### 磁力链（需 BT/网盘）（2 站）

- 站点：🧲新6V、🧲电影港
- 错误：返回 magnet 链接，需 BT/网盘客户端；不属于可直接播放的采集直链

## 五、可用站点（32）

拿到真实媒体地址（直链或 playerContent 解析出的 m3u8/mp4/mpd）才算通过。

| 站点 | 爬虫 | 分类 | 结果 |
| --- | --- | --- | --- |
| 🅰剧圈圈 | jar/csp_App99 | 电影 | 直链 https://setup.ffzy-ting.com/20261223/49263_4ffd6130/index.m3u8 |
| 🅱️演唱会 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🅰半日 | jar/csp_App99 | 电影 | 解析出 http://43.248.3.46:7788/m3u8/pan11.php/p/169a90488af94003754bed9fcc4bc71b.m3u8 |
| 🎬星星短剧 | jar/csp_XydjAmns | 剧场 | 直链 http://qiniu.jxkfxz.com/FHD/wz_mp41208honjun1.mp4?sign=5e58955edb7488da9d07e3c8076bf450&t=6b2d817f |
| 🎬欢喜短剧 | jar/csp_XfdjAmns | 新剧 | 解析出 https://ty-course.video.yximgs.com/mediacloud/lightks/lightks_course_video/bd4b0bdbd3929308-346bfd1dbcb40f88484949faeaa97e42_hlssl200_1080p. |
| 🅱️少儿 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🐟斗鱼 | jar/csp_Douyu | 网游竞技 | 解析出 https://stream-hefei-cu-61-241-139-140.edgesrv.com:8443/live/138243rxRx2mY3Pe_4000.flv?wsAuth=7ad66e7d74077c12ec71c4aeb4a3ff54&token=web-h5- |
| 🅱️戏曲 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🏣本地文件 | jar/csp_LocalFile | 本地文件 | 直链 /storage/emulated/0/rb.m3u8 |
| 🅰电影天堂 | jar/csp_AppDrama | 电影 | 解析出 https://onvideo-safety.ssrcdn.com/ksc2/YJ2AMflXvNV4ThEuexioNufQF5dn_HD39O0y-m1qPjXv19CvdK4VpAJ-wqWrc85jz8yj9tEckGy04JVEploU1kWjqjxcMbOX_Bnk3 |
| 🅱️高中 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🅰苹果 | jar/csp_AppDrama | 电影 | 解析出 https://onvideo-safety.ssrcdn.com/ksc2/YJ2AMflXvNV4ThEuexioNufQF5dn_HD39O0y-m1qPjXv19CvdK4VpAJ-wqWrc85jz8yj9tEckGy04JVEploU1kWjqjxcMbOX_Bnk3 |
| 🅱️小学 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🅱️哔哩影视 | jar/csp_BiliFilm | 电影 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117680929507743&cid=43933108546&qn=127 |
| 🍌小黄人 | jar/csp_AppV7Amns | 电影 | 解析出 https://svip.tyghyj.com/wug/cloud/flv/e61bdf2d4dc0a89d6bb3a6e493429c39/bfede4b35e52ca2c085ad60807266a9b/6b2d49539d207.m3u8?auth_key=17981300 |
| 🐯虎牙 | jar/csp_Huya | 网游 | 解析出 https://al.flv.huya.com/src/2367547387-2367547387-10168538598895255552-4735218230-10057-A-0-1-imgplus.flv?wsSecret=3665653703addcf8500a5a27b |
| 😹傻样 | jar/csp_kongbai | 梅 | 直链 ff86f6fcf99b+bdd97215f5cb49209c34889a1db0a947_812d5b7afd7f7239cd8cb262590ff3d5+寻灵入魂+Cek Khodam.2026.1080p.中字.mp4 |
| 📦师兄 | jar/csp_AppV7Amns | 电影 | 解析出 https://onvideo-safety.ssrcdn.com/ksc2/0hcSeHoCYCNEeV2TZhry2Rq1zlymVe0C3bZWskGzSXOPiPQ3jdMKFf0KPq7K7VaXF-I05pwQ9vA8f1krAEjUlGwlkyVHHsBLpeOgs |
| 🅱️初中 | jar/csp_Bili | 推荐 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117824542480441&cid=44646271944&qn=127 |
| 🚀冬天 | jar/csp_NewGrV2Amns | 电影 | 解析出 http://127.0.0.1:9979/proxy?do=GrPxx&pdata=eyJkb21haW4iOiJodHRwOlwvXC9keXVwLnJ1eGlhbmdzdWlzdS5jbiIsInBhdGgiOiJcL3ZvZFwvbTN1OFwvMVwvMjAyNlwvM |
| 📦咸鱼 | jar/csp_AppV7Amns | 电影 | 解析出 https://p3-imcloud-sign.byteimg.com/tos-cn-i-3jr8j4ixpe/1b74689278044f4a9fa9fce1a68bdc37~tplv-4q3nkbmfbv-image.image?a=1519&ch=2&cr=3&dr=5&e |
| ⭐杜北 | jar/csp_DubkAmns | 电影 | 解析出 https://vid.dbokutv.com/20261223/ppotb62-S71lT2yliZApDBSvkYzBsrmD3fpCJWlRdPlP2ymk9Qy6PvUNfvBJ4mE31GBJ0nCqL1GZCrC2vjS34/chunklist.m3u8 |
| 📦柠檬 | jar/csp_AppV7Amns | 电影 | 解析出 https://svip.tyghyj.com/wug/cloud/flv/9ea63158a30f60af654d6a04022f6f95/dbb79adafc56b5eac4d9e44869e00df9/6b2d496f0f36c.m3u8?auth_key=17981300 |
| 🍿梦栖 | jar/csp_AppMqAmns | 电影 | 解析出 https://vod3.nty.tv189.cn/6/ol/st02/2024/11/22/Q4M_883b8501-66dc-42d8-9dbf-bc9fbd6d533c.mp4.m3u8?end=300&sign=15976da944a4d4b6f248f355a487aa |
| 📦浮舟 | jar/csp_AppV7Amns | 电影 | 解析出 https://szxzwxsns.video.qq.com/251/20302/stodownload?encfilekey=Cvvj5Ix3eewK0tHtibORqcsqchXNh0Gf3sJcaYqC2rQD2311Chdlob1tVlJ8KrfgAAKR8zMpowAj |
| 📦衔石 | jar/csp_AppV7Amns | 电影 | 解析出 https://cambrian-video-origin.cdn.bcebos.com/8dec8bbde0eeabec88da37ecaecf295c.mp4 |
| 🍿雪梨 | jar/csp_AppPtbAmns | 电影 | 解析出 https://onvideo-safety.ssrcdn.com/ksc2/YJ2AMflXvNV4ThEuexioNufQF5dn_HD39O0y-m1qPjXv19CvdK4VpAJ-wqWrc85jz8yj9tEckGy04JVEploU1kWjqjxcMbOX_Bnk3 |
| 🏃‍♀️追剧吧 | jar/csp_XBPQ | 电影 | 解析出 https://v.lfthirtytwo.com/20260910/10394_54c1b494/index.m3u8 |
| 🅰华谊 | jar/csp_AppDrama | 电影 | 直链 https://v.fengbao15.com/video/GROTESQQQUEguaiyi/b2b45850e1b0/index.m3u8 |
| ⭐爱看机器人 | jar/csp_AiBotAmns | 电影 | 直链 https://vv.jisuzyv.com/play/dNk7ZNKe/index.m3u8 |
| 🅱️哔哩哔哩 | jar/csp_Bili | 电影 | 解析出 http://127.0.0.1:8879/dash.mpd?do=bili&type=video&aid=117839507752437&cid=44725372194&qn=127 |
| 🐱嗷嗚动漫 | jar/csp_DMlmmAmns | 日本动画电影 | 直链 https://yun.92cj.com/video/dmhls/gaosugongludeduotianshi.m3u8&t=hls&ct=1 |

## 六、判定边界（这些「不可用」不等于永久失效）

1. **单环节 15 秒预算**：预算取设置里「单源超时」（5–20s，默认 15s）。标「超时」的 17 站（分类超时 12 + 列表超时 2 + 详情超时 3）只说明本次 15s 内没返回，弱网/站点慢时会误判，需要复测。
2. **未做解析接口嗅探**：4 站 playerContent 返回的是播放页/网页，真实播放会交给 parses 嗅探，本次判定为「不可用」但实际可能能播（如 `农民`、`厂长`、`下饭推荐`）。
3. **磁力/网盘站**：`新6V`、`电影港` 返回 magnet，需要 BT 或网盘客户端，不适用「采集站直链可播」口径。
4. **本地文件站**：`本地文件` 走 `/storage/emulated/0/rb.m3u8`，属于本地播放，不参与采集能力评价（本次判为可用）。
5. **jar 的 md5 与订阅声明不一致**：订阅声明 `2fe20a92…`，实际 jar 为 `66c1cd3f…`；项目按「声明过该 URL 即信任」放行，未影响本次加载，但站点行为可能与订阅作者发布时不同。
6. **可用站点也可能播放失败**：本次只验证「拿到媒体地址」，没有实际起播验证 CDN 可播性（403/地区限制/时效签名另计）。

## 七、复现方法

- 应用内：设置 → 视频源 → 「分类巡检（电影分类）」，跑完在
  `/sdcard/Android/data/com.tvbox.app/files/category-audit.md` 生成同样的报告；
- adb：
  ```cmd
  adb -s 192.168.1.37:5555 shell am force-stop com.tvbox.app
  adb -s 192.168.1.37:5555 shell am start -n com.tvbox.app/.MainActivity --es audit category
  ```
  约 4–25 分钟（85 站、3 并发），完成后 pull 上述文件。
