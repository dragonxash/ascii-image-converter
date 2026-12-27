# ASCII 图片转换器

> 一个把照片变成字符画（ASCII Art）的工具，**双向可用**：图片能转成字符画，字符画也能转回图片。
> **安卓 App + Windows 桌面版 + 网页版**三端齐全，共用一套核心算法，转换全程本地跑。
> 从 [tAsciiArtPlayer](https://github.com/Tans5/tAsciiArtPlayer) 的图片转换模块抽出来独立成型，
> 去掉视频播放等整套依赖；安卓版 1.6.14 起内嵌离线二维码文件传输（Decimen），安装包约 **2.1 MB**。

`Converts photos to ASCII art and back — Android, Windows and Web, fully local.`

[![Release](https://img.shields.io/badge/release-v1.6.14-blue)](../../releases/latest)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)
[![minSdk](https://img.shields.io/badge/minSdk-26-orange)]()
[![Platforms](https://img.shields.io/badge/platform-Android%20%7C%20Windows%20%7C%20Web-purple)]()

**🌐 网页版在线使用（免安装，手机/电脑浏览器打开即用）：<https://dragonxash.github.io/ascii-image-converter/>**

| 项 | 安卓版 | Windows 桌面版 | 网页版 |
| --- | --- | --- | --- |
| 工程目录 | `AsciiConverterApp/` | `AsciiConverterDesktop/` | `AsciiConverterWeb/` |
| 版本 | **1.6.14**（versionCode 31） | 1.0.0 | 1.0.0（对齐 1.6.13 功能） |
| 系统要求 | Android 8.0（API 26）+ | Windows 10 / 11 x64 | 任意现代浏览器（Chrome / Edge / Safari） |
| 界面语言 | 简中 / EN / 日本語 / 跟随系统 | 简中 / EN / 日本語 | 简中 / EN / 日本語 |
| 体积 | release 约 2.11 MB（含内嵌离线 QR 传输） | 约 220 MB（含 runtime） | 纯静态，无安装包 |
| 联网 | 转换本地跑；检测更新可关；二维码传输无需网络 | **完全离线** | **完全离线**（页面加载后不上传任何数据） |
| 权限 | `INTERNET` + 存储权限 + `CAMERA`（仅收文件时按需申请） | 无特殊权限 | 无（图片只在本地浏览器处理） |

---

## 一、快速开始

### 直接用网页版

打开 <https://dragonxash.github.io/ascii-image-converter/> 即可，**无需安装**，iOS / 安卓 / Windows / macOS 的浏览器都能用，
转换全程在浏览器本地完成、图片不上传。功能与桌面端基本一致（7 预设、伪装图片、批量、文本导入识别、TXT/ASP/图片导出等）。

> **1.6.11 起是 PWA**：手机浏览器菜单里选「添加到主屏幕」/「安装应用」，就能像原生 App 一样从桌面图标打开、离线使用
> （Service Worker 会缓存全部静态资源）。桌面 Chrome/Edge 地址栏右侧也会出现安装图标。
> 想彻底离线部署，也可以把 `AsciiConverterWeb/` 整个目录下载下来，用任意静态服务器打开
> （ES module 需要 http 协议，直接双击 `file://` 打开会被浏览器拦截）。目录里的 `selftest.html`
> 是内置自测页，可验证各算法在浏览器里是否正常。

### 装到手机

到 [Releases](../../releases/latest) 下载最新版 APK（如 **`ascii-converter-1.6.14.apk`**）直接装。
Release 附件用 ASCII 文件名只是为了下载链接稳定。

> 提示「未知来源应用被禁止」时，去系统设置给对应的文件管理器/浏览器开一下
> 「允许安装未知应用」。从 1.0.0 起包名与签名密钥从未变过，**任何历史版本都能直接覆盖安装**。

### 装到 Windows 电脑

到 [Releases](../../releases/latest) 下载 **`ascii-converter-PC-Windows-x64.zip`**，解压后双击
`ASCII图像转换器.exe` 即可，**免安装、自带 JRE、完全离线**。

> 注意 zip 要**整个解压**再用：exe 依赖同目录的 `app/` 与 `runtime/`，不能把 exe 单独拎出来运行；
> 解压后的文件夹可以整体搬移到任意位置。

### 自己编译

两端各自独立构建，都带 Gradle wrapper。

**安卓版**（`AsciiConverterApp/`，Gradle 8.14.3）：

```bash
cd AsciiConverterApp

# 调试包
./gradlew assembleDebug

# release 包（需要先配好签名，见「签名」一节）
./gradlew assembleRelease
```

需要本机有 **JDK 21** 与 **Android SDK（platform 36 + build-tools 36.0.0）**。
仓库根目录的 `build-app.sh` 是原始项目用的一键脚本，它假设工作区里存在 `.build-env/`
（便携 JDK/SDK/Gradle，**不在本仓库内**），克隆下来直接用 `./gradlew` 即可。

**Windows 桌面版**（`AsciiConverterDesktop/`，Compose Multiplatform 1.8.2）：

```bash
cd AsciiConverterDesktop

# 自测（三预设转换 + 各格式导出 + 静态/动画 WebP）
./gradlew selftest

# 生成 uber jar，产物在 build/compose/jars/
./gradlew packageUberJarForCurrentOS
```

需要 **JDK 21**。要打成免安装 exe 可用 `jpackage --type app-image`（见工程内说明）。
桌面端把安卓 `android.graphics.*` 等 API 用薄 shim 顶掉，**核心算法源码直接复用**、无需改写。

### 跑校验脚本

项目不带单元测试，改用 **23 个静态校验脚本**把算法常量、字符串格式、源码结构、界面语言配置、输出格式钉住：

```bash
# 根目录 12 个：字符表常量、占位符、源图链路、抖动、调色板、ANSI 往返、伪彩、量化、
#              release 字符表、预览缩放、界面语言、输出格式
for f in verify_*.py; do python "$f" && echo "PASS $f"; done

# deliver/ 下 11 个（同一批脚本，从交付目录再跑一遍，防止路径写死导致的假通过）
cd AsciiConverterApp/deliver
for f in verify_*.py; do python "$f" && echo "PASS $f"; done
```

`verify_consts.py` 需要 `repo/` 与 `lib-ref/` 两个目录在场（本仓库已包含），
所以它只留在根目录、不进 `deliver/`。

---

## 二、它是怎么工作的

```mermaid
flowchart LR
    A["图片来源<br/>相册 / 文件选择器 / 拍照"] --> B["读一次流<br/>落到 App 私有缓存"]
    B --> C["解码 + 降采样<br/>Exif 方向校正"]
    C --> D["缩放到字符网格<br/>补偿字符高度比"]
    D --> E["逐格求平均色<br/>BT.601 亮度"]
    E --> F["查 92 级字符表"]
    F --> G{"样式"}
    G --> H["纯字符"]
    G --> I["原图色 + 字符"]
    G --> J["PC-98 16 色<br/>+ 抖动"]
    H --> K["渲染 / 存图 / 分享 / 导出 TXT"]
    I --> K
    J --> K
```

**核心是 BT.601 亮度 + 92 级字符表，逐格映射**：

1. 按「字符宽度」把原图缩放到对应的字符网格。字符本身不是 1:1 高宽比，
   所以纵向要多除一个比例系数，否则画面会被压扁。
2. 每个网格单元求平均颜色，算亮度 `luma = 0.299R + 0.587G + 0.114B`。
3. 亮度去查 92 项字符表（从最稀疏的空格一路排到最密的 `@`）：

   ```
    .-':_,^=;><+!rc*/z?sLTv)J7(|Fi{C}fI31tlu[neoZ5Yxjya]2ESwqkP6h9d4VpOGbUAKXHm8RD#$Bg0MNWQ%&@
   ```

   这套逻辑与原仓库 `AsciiArtImageFilter` 的 GLSL 实现**逐字节对齐，算法未改动**。
4. 逐格绘制：先铺底色（彩色填充就垫原图颜色），再把字符画上去。

**反向（字符画 → 图片）**：每个字符在 92 级表里的下标反查回亮度，重建灰度网格，
走同一套渲染。已用 Python 验证：92 个字符全能定位，亮度来回转换**最大偏差 1 级**
（平均 0.196 级）。

### PC-98 画风（在 `Pc98Quantizer` 里）

**第一步，量化**——中位切分（median cut）从画面里挑 ≤16 个代表色。
两个容易写错、且都会白白浪费色位的地方：

- **判停看「不同颜色的个数」，不能看「桶的个数」**。平均色会被吸附到 12 位网格上，
  两个不同的桶很容易撞到同一格点，按桶数判停会剩一堆重复色（实测 16 个槽位只给出 6 种色）。
- **选桶要按「桶内还有几种量化色」挑，不能只看原始通道跨度**。按跨度挑会挑到
  「跨度很大但量化后只有一种色」的桶，白劈一次。

大块平涂的画面（正是 PC-98 CG 那种）最容易踩这两个坑。

**第二步，抖动**——1.6.2 起是**四族 14 种算法**。UI 上四个族按钮，短按选该族代表算法、长按弹菜单选同族其他算法：

| 族 | 算法 | 做法 |
| --- | --- | --- |
| 不抖动 | 最近色 | 每格取最近色，加权距离 `3R² + 6G² + B²`（权重偏绿，接近人眼） |
| 有序抖动 | Bayer 2×2 / 4×4 / 8×8 / 16×16、聚点半色调 | 阈值矩阵加固定偏移。偏移幅度取「调色板内相邻两色的平均距离」，**不用魔数**，换任何一套 16 色都能自适应 |
| 误差扩散 | Floyd–Steinberg / Atkinson / Stucki / Burkes / Sierra Lite / Jarvis–Judice–Ninke | 把误差按各算法的权重摊给邻居。用浮点缓冲带上小数，否则误差会被截断抹平；FS 是 7/16、3/16、5/16、1/16 |
| 噪声抖动 | 蓝噪声、白噪声 | 蓝噪声用 IGN 公式直接算阈值，无可见网点图案；白噪声用确定性整数哈希，**同一张图反复渲染不闪** |

旧算法的存储名 `None` / `Ordered` / `Diffuse` 保留，老参数与预设都能正常读出。

### 权限最小化的设计

图片处理的正常路径**不需要任何存储权限**，全建立在「用户选中即授权」的系统 API 上：

| 场景 | 用的 API | 为什么不需要权限 |
| --- | --- | --- |
| 从相册选图 | 照片选择器 `PickVisualMedia` | 用户选中的那一个文件即授权 |
| 从文件里选图 | SAF `OpenDocument` + 持久化读权限 | 同上 |
| 拍照 | `ACTION_IMAGE_CAPTURE` + FileProvider + **显式 `grantUriPermission`** | 写文件的是系统相机 App，我们只拿 Uri |
| 存图到相册 | `MediaStore` insert | API 29+ 分区存储下插入自己的媒体不需要权限 |
| 检测更新（1.6.2+） | `HttpURLConnection` 访问 GitHub Releases API | 唯一的联网点，菜单开关默认关闭；开启后启动时查一次 |

**1.6.10 起新增读媒体权限，作为「照片选择器返回的 Uri 读不出来」时的兜底**：
少数机型（如一加 13 / ColorOS）上 picker 返回的 `content://media/picker/...` 临时文件会
`ENOENT`，此时改走 `MediaStore` 查询URI，就需要读权限。三类权限按系统版本分级申请：

| 权限 | 生效系统 | 说明 |
| --- | --- | --- |
| `READ_MEDIA_IMAGES` | Android 13+（API 33） | 读取图片 |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Android 14+（API 34） | 「选中的照片」部分授权，够用即可 |
| `READ_EXTERNAL_STORAGE`（`maxSdkVersion=32`） | Android 12 及以下 | 老系统读权限 |

这些权限**只在兜底路径真正触发时才会弹窗申请**，正常选图不受影响。`INTERNET` 权限依旧
默认关闭（只服务「检测更新」），关闭时不产生任何网络请求。

**拍照那条是 1.4.5 最贵的一课**：`grantUriPermissions="true"` 只是「**允许**授权」，
≠「已授权」。androidx 的 `ActivityResultContracts.TakePicture()` 的 `createIntent`
**只做 `putExtra(EXTRA_OUTPUT, uri)`、一次 `addFlags` 都没有**（反汇编 1.11.0 确认）
→ 相机没有写权限 → 我们指定的文件是 **0 字节**。

```mermaid
flowchart TD
    S["点「拍照」"] --> Q["queryIntentActivities<br/>按包名逐个 grantUriPermission"]
    Q --> I["StartActivityForResult<br/>自己发 ACTION_IMAGE_CAPTURE"]
    I --> R{"相机结果"}
    R -->|1. 指定文件有内容| OK["直接用"]
    R -->|2. 回传 Uri| OK
    R -->|3. 缩略图 Bitmap| OK
    R -->|全失败| E["弹框：没有拿到照片<br/>并给「改用选图」出口"]
    R -->|用户按返回键| N["什么都不做"]
```

三条回退路 + 全失败必须弹框（**不能静默 return**），否则用户看到的就是
「拍完回来还显示『还没有图片』，而且一声不吭」。

### 输出图片格式（PNG / JPG / BMP / GIF）

设置面板底部多了一项「输出图片格式」。**存图、分享、批量页「全部保存」三处共用这一个设置**——
所以批量页不用自己再列一项，改一次三处一起变。

格式只影响**导出时的编码方式**，**不影响画面内容**：渲染出来的始终是同一张 ARGB_8888 位图。

| 格式 | 特点 |
| --- | --- |
| **PNG**（默认） | 无损、带 alpha、兼容性最好 |
| **JPG** | 有损压缩、体积小，**没有 alpha**（本 App 的位图本来就铺满背景色、不透明，无损失） |
| **BMP** | 24 位**无压缩**，不用解码器也能读。**Android 压根没有 BMP 的 `Bitmap.CompressFormat`**，所以编码器是手写的（`core/BmpEncoder.kt`） |
| **GIF** | 动画/静态都行。**Android 同样没有 GIF 的 `Bitmap.CompressFormat`**，编码器也是手写的（`core/GifEncoder.kt`）：median-cut 256 色量化 + Floyd-Steinberg 抖动 + LZW |

手写位图编码器有三个容易错的地方：**像素是 BGR 不是 RGB**（写反了红蓝互换）、
**每行按 4 字节对齐**（漏了整张图斜着走）、**自底向上**（写反了整张图上下颠倒）。
这三个错编译期查不出来，所以这个编码器**不依赖任何 Android API**，
以便离线编译运行、拿产出字节去和独立实现逐字节对拍——实测 174 字节完全一致。

---

### 图片伪装（双帧动画 + 幻影坦克）

工具栏右上角的面具按钮打开伪装面板，两种手法可切换：

**① 双帧动画（WebP）** —— 第一帧是"外显图"（聊天预览看到的那张），第二帧是"隐藏图"（点开原图才显示）。
Android 没有动画 WebP 编码 API，所以走的是「`Bitmap.compress` 出静态 VP8 流 → 手工拼 RIFF/VP8X/ANIM/ANMF 容器」的路子（`core/WebpDisguise.kt`）。

容器有两个坑，都是从真实样本里逐字节 diff 出来的：

- **ANMF 帧头是 16 字节**（flags 只占 1 字节），不是某些资料写的 17 字节——差 1 字节整个文件就解不出来；
- **loop count 用 1**（播一遍停在最后一帧）而不是 0（无限循环），否则点开原图会在两帧之间来回闪，伪装当场露馅。

**但这条路在 QQ 上是走不通的**：QQ 走「图片」方式发送会把动画 WebP **转码成静态图**（实测只剩第 1 帧），
所以才有了下面的幻影坦克。

**② 幻影坦克（Mirage Tank）** —— 一张**静态 PNG** 里同时藏两图：

- **RGB 通道**放「里图」，肉眼直接看就是它；
- **alpha 通道**放「表图」的灰度结构，**叠在纯色背景上才看得出轮廓**。

两图靠灰度正交分离：里图乘缩放系数、表图做反相缩放，两者灰度差就是 alpha：

```
a = clamp((255 + 里图灰度×scale_i − 表图反相灰度) / 255, 0, 1)
```

面板里有 5 个可调参数（里图混合权重 / 里图色阶缩放 / 里图去色 / 表图色阶缩放 / 表图去色），
拖动即时重算，预览可在「输出图 / 白底合成 / 黑底合成」之间点选切换——
白底和黑底那两张才是表图长什么样。

算法移植自 [TankFactory/Mirage_Colored](https://github.com/TankFactory/Mirage_Colored)（MIT），
**逐行对齐原实现**，包括 JS 那些容易翻车的数值语义：

| 细节 | 原实现（JS） | 本项目（Kotlin） |
| --- | --- | --- |
| 写入类型 | `Uint8ClampedArray`：先 clamp 到 [0,255]，再 **round half to even** | `clampRound()` 同规则（`Math.rint`） |
| 浮点精度 | float64 | **必须用 `Double`**——用 `Float`(32 位) 会让同参数出图差 ±1 |
| 彩色分支 alpha | `(255 + li − lc) / 255` | 同 |
| 黑白分支 alpha | `255 + li − lc`（**不除 255**） | 同 |
| `a = 0` 除零 | NaN / ±Infinity → clamp 成 0 / 255 | `zeroLike()` 同 |

`core/MirageTank.kt` 刻意**不依赖任何 Android API**，因此可以离线编译成普通 JVM 程序，
和一份忠实复刻 JS 语义的 Python 参考实现**逐像素对拍**——实测 0 个通道不匹配：

```bash
bash tools/verify-mirage/run_verify.sh
```

脚本用 Gradle 缓存里的 `kotlin-compiler-embeddable` 编译（不联网、不给 App 加测试依赖），
测试素材也是脚本现场合成的，仓库里不留二进制素材。

---

### .asp 字符画压缩格式

字符画是纯文本，体积随尺寸线性增长。本 App 定义了一个 `.asp` 容器把文本压到可直接传输的大小：

| 项 | 实测（1152×2048 原图，800 列） |
| --- | --- |
| 原始文本 | 556 KB |
| `.asp` | 47 KB |
| 压缩比 | **11.7×** |

- 结构：`ASP1` 魔数 + 版本 + 列数 + 行数 + 未压缩字节数 + gzip 正文（16 字节头，小端）
- 不用 RLE：实测 `RLE + gzip` 反而更大（50 KB vs 47 KB），因为破坏了 gzip 的局部连续性
- 导出：文字结果面板 →「导出 asp」，落到系统「下载」目录
- 导入：导入文字面板 →「导入 asp」，自动还原文本与列宽；超过 60000 字符时跳过编辑框直接渲染

完整规范见 [`docs/ASP_FORMAT.md`](docs/ASP_FORMAT.md)，可独立实现（`gunzip` 即可解出正文）。

## 三、验证记录

本项目**从头到尾没有真机 / 模拟器**，所有结论都来自
「编译验证 + 包内核对 + 算法级离线验证」。诚实列出：

| 验证项 | 方法 | 结果 |
| --- | --- | --- |
| 编译 | `assembleRelease` + `assembleDebug` | `BUILD SUCCESSFUL` |
| 代码级编译警告 | `grep -c "^w: file://"` 构建日志 | **0 条** |
| 静态校验脚本 | 根目录 12 个 + `deliver/` 11 个 | **23/23 PASS** |
| 界面语言四处配置 | 枚举 ↔ `res/values-*` ↔ `locales_config` ↔ `localeFilters` | 对齐；三语言键集与占位符零偏差 |
| **BMP 编码器字节正确性** | 离线真编译真运行 + **另写一份独立实现逐字节对拍** | **174 字节完全一致**；头部字段全对、35 像素全对、行对齐填充全为 0 |
| 日文资源是否真进包 | `aapt2 dump badging` / `dump resources` + 字节层复核 `resources.arsc` | `locales: '--_--' 'en' 'ja'`；`app_name` 有 `(ja) "ASCII 画像コンバーター"` |
| 字符表常量 | 与上游 GLSL 逐字节比对，Python 复刻查表 | 一致（含「源码注释写 95 级、实测 92 项」的修正） |
| 亮度往返 | 92 字符全量转换 | 最大偏差 1 级，平均 0.196 级 |
| release 包内容 | ZIP 条目级比对（781 条 CRC/尺寸/时间戳） | 与交付包**全部一致** |
| 签名 | `apksigner verify --print-certs` | v2 方案通过，RSA 2048，证书 SHA-256 `37c4513…` |
| **1.6.10 相册选图** | **真机实测**（用户实机） | **选图链路读图正常，修复闭环**——这是本项目首个真机验证项 |
| 体积 | 与上一版对比 | release 1.62 MB（原 App 43 MB；1.5.0 比 1.4.5 多 13.5 KB 正是日文资源，1.6.0 再多 2.5 KB，1.6.1 只多 300 B，1.6.3 比 1.6.1 多约 17 KB——14 种抖动算法 + Mod 系统） |

### 一个容易误判的点：重建包的哈希和交付包不一样

在本机重新编译出的 release APK，**字节数与交付包相同（1,665,512 B），但 sha256 不同**。
这不是损坏——逐层查证过：

| 比对层 | 结果 |
| --- | --- |
| ZIP 条目集合 | 781 条完全相同，无增无减 |
| 逐条 CRC / 压缩尺寸 / 时间戳 | 全部一致 |
| 字节差异 | 4435 字节，**全部落在 APK 签名块内**（`v2 签名块 0x7109871a` 与 `verity padding 0x42726577` 逐字节相同） |
| 差异所在子块 | 一个 id 为 `0x504b4453` 的辅助块，公开 APK 签名规范未收录，高熵、每次构建都变 |

**已验证的**：受 v2 签名保护的内容与 **v2 签名块本身都逐字节一致**，
4435 字节的差异 100% 落在那一个 `0x504b4453` 子块里——它高熵（99.4% 的字节都不同）、
不含可读字符串、也不是压缩流，且**每次构建都变**。

**倾向的解释（推断，未证实）**：RSA PKCS#1 v1.5 签名本身是确定性的——这正好解释了
为什么 v2 签名块能逐字节相同——所以差异只能来自签名块里那部分与构建相关的内容，
**最可能是签名块的随机填充**。该块的确切用途没能在公开规范里找到；
要定论得去查 apksig 源码，**这里不下这个结论**。

**无论如何都不影响可安装性与内容完整性**：`apksigner verify` 通过、证书指纹一致、
781 个 ZIP 条目逐字节相同。
→ 跨机重建的包不能用交付哈希表校验；要证明内容一致就比 ZIP 条目。

> 顺带一条教训：**别手写解析 APK 签名块来判断签名算法**。签名算法 ID 是嵌在
> 多层 length-prefixed 结构里的，很容易读错（本次就误读成了 ECDSA，实际是 RSA）。
> 要算法就调 `apksigner verify --print-certs` 或 `keytool -list -v`，别自己数字节。

---

## 四、已知限制（未验证的东西）

**必须说清楚**：

- **全程没有真机 / 模拟器**。所有「修好了」的结论机制链是完整的（有的甚至是反汇编定下来的），
  但**手感类的东西一律没验过**。
- **1.4.5 的拍照修复**：那台机器上「拍照」最终交给哪个应用这边看不到，
  所以「回传 Uri / 缩略图 Bitmap」两条回退路够不够用，**只能上手看**。
- **1.4.4 的甩动手感、1.4.3 的缩放手感没验过**——手势是静态校验一条都测不出来的东西。
- **1.4.1 修的相册 `ENOENT`** 只在一加 13（ColorOS / Android 15）上复现过，
  「原来真的只开了一次流」这个前提没在真机验。
- **1.4.2 的批量页 SAF 多选入口**，一次都没在真机上点过。
- **1.4.0 的「文字结果」闪退**根因是推出来的（占位符类型不匹配），没复现过原始崩溃。
- **1.6.2 / 1.6.3 的功能测试交由用户自行验证。** 编译与静态校验全过、APK 已装机确认版本，
  但 14 种抖动算法的画面观感、彩虹色 / 中文字符表 mod、检测更新联网链路未做自动化功能测试。
- **1.6.1 的 3 个 UI 修复也没做真机复测。** 按用户要求只做编译与静态校验；
  Toolbar 标题、底部按钮换行、Toast 语言是否都对，请装机确认。
- **1.6.0 的 BMP 输出在真机上已验过一次**（一加 8 Pro / Android 16：系统相册能打开、显示完整字符画），
  但其它品牌看图 App 的兼容性、以及 JPG 画质观感（质量 95）仍只能上手看。

**原待办，均已在 1.6.11 解决**

- ~~「文字结果」面板只能滚不能缩放~~ → 1.6.11 给该面板加了 −/+/复位 字号缩放（1× 是"刚好铺满"的自动字号，0.25×–8× 步进），不动测量规则、保持可选中复制。
- ~~缩放倍数记忆——换图固定回 1×~~ → 1.6.11 三端都记住缩放倍数：换图/重启恢复上次倍数，点复位角标才回 1×。

---

## 五、文件结构

```
.
├── AsciiConverterApp/            ← 安卓 App 工程
│   ├── app/
│   │   ├── build.gradle.kts      ← 签名配置从 keystore.properties 读取（见「签名」）
│   │   ├── proguard-rules.pro
│   │   └── src/main/             ← Kotlin 源码 + 布局/资源
│   ├── gradlew / gradle/wrapper/ ← Gradle 8.14.3 wrapper
│   └── deliver/                  ← 交付目录（APK / 完整说明 / 每版更新说明 / 校验脚本 / pc98 教程）
├── AsciiConverterDesktop/        ← Windows 桌面版工程（Compose Desktop）
│   ├── build.gradle.kts          ← Compose 1.8.2 / Kotlin JVM 21 / webp-imageio / selftest 任务
│   ├── gradlew / gradle/wrapper/
│   └── src/main/kotlin/
│       ├── com/dragonxash/asciiconverter/
│       │   ├── core/             ← 从安卓版零改动复用的核心算法
│       │   └── desktop/          ← 桌面 UI（AppScreen / StyleSettings / 各对话框 / 预览）
│       └── android/ + androidx/  ← API shim（仅为复用核心算法，不参与 UI）
├── tools/verify-mirage/              ← 幻影坦克算法的桌面验证（Python 参考实现 + Kotlin 对拍）
├── mods/                             ← 2 个示例 mod .json（彩虹中文 / 日文假名，可直接导入）
├── verify_*.py                       ← 校验脚本（含需 repo/ 与 lib-ref/ 的 verify_consts.py）
├── build-app.sh / build.sh       ← 原始一键构建脚本（依赖工作区里的 .build-env，不在仓库内）
├── gen_*.py / extract_table.py   ← 图标与常量生成脚本
├── repo/                         ← 参考实现 tAsciiArtPlayer 源码快照（Apache-2.0，见 NOTICE）
├── lib-ref/                      ← 从参考实现抽出的比对用片段（Apache-2.0，见 NOTICE）
└── deliver/                      ← 独立成 App 之前给上游做的图片转 ASCII 补丁与 demo
```

### 签名

**keystore 不在本仓库里。** 要出签名 release 包：

`AsciiConverterApp/keystore/asciiconverter.jks` 放好密钥，再在 `AsciiConverterApp/` 下建
`keystore.properties`（已被 `.gitignore` 忽略）：

```properties
storeFile=keystore/asciiconverter.jks
storePassword=<你的口令>
keyAlias=asciiconverter
keyPassword=<你的口令>
```

没有该文件时 release 会打成**未签名**包，仍然能正常编译，克隆下来直接构建不会卡住。

公开的证书指纹（可用来核对你手上的 APK 是否出自同一密钥）：

| 项 | 值 |
| --- | --- |
| 密钥算法 | RSA 2048 |
| 证书 SHA-256 | `37c4513128ebfa3c7162eadbd92f1acc12e71ece6e6421d4d5b4fc8163dbb369` |
| 证书 SHA-1 | `667db71aa3377491cc789b5e2f7c47b94c296c24` |

```bash
apksigner verify --print-certs 你的.apk
```

### 加一门语言要动**四处**（少了任何一处都是静默失效）

界面语言由 `core/AppLanguage.kt` 的枚举驱动，新增一门语言必须同时改这四处——
**漏掉任何一处都不会报错**，只会"选了没反应"或"部分界面还是旧语言"：

| # | 位置 | 漏掉会怎样 |
| --- | --- | --- |
| 1 | `core/AppLanguage.kt` 的枚举项 + `selectable` | 语言菜单里根本没有这一项 |
| 2 | `res/values-<tag>/strings.xml` 补齐**全部**键 | 缺的键**静默回退成中文**（不报错），界面里会中英混杂 |
| 3 | `res/xml/locales_config.xml` 加 `<locale>` | Android 13+ 系统设置里看不到这门语言 |
| 4 | `app/build.gradle.kts` 的 `localeFilters` 加 `<tag>` | **资源被 aapt 直接裁掉** → 装机后"选了没反应、还是中文"，而本地编译毫无异常 |

第 4 条最容易漏：`localeFilters` 是个**白名单**，加了资源目录却没加进白名单，
编译器一个字都不会说。这四处的一致性由 `verify_locales.py` 钉住（20 项，含反向验证）。

翻译时还要注意：`%1$s` / `%2$d` 这类**格式占位符必须原样保留**（少一个会在运行时闪退），
字面量 `%` 必须写成 `%%`，换行用 `\n`。

> 顺便说明：默认资源 `values/` 本身就是中文，所以**没有 `values-zh/` 目录**，
> aapt2 报的语言列表是 `locales: '--_--' 'en' 'ja'`，其中 `--_--` 就是那份中文默认资源。

### 技术栈

**安卓版**

| 项 | 版本 |
| --- | --- |
| AGP | 8.11.1 |
| Kotlin | 2.2.0 |
| Gradle | 8.14.3 |
| compileSdk / targetSdk | 36 |
| minSdk | 26 |
| Java 目标 | 17（用 JDK 21 编即可） |
| UI | 传统 View + ViewBinding（`ZoomPaneLayout` 为自写缩放容器）；文本预览用 WebView + HTML 虚拟滚动 |

**Windows 桌面版**

| 项 | 版本 |
| --- | --- |
| Kotlin/JVM | 21 |
| Compose Multiplatform | 1.8.2 |
| UI | Jetpack Compose + Material 3 深色主题（终端绿配色，对齐手机端样式） |
| WebP 编码 | `org.sejda.imageio:webp-imageio`（内含 native libwebp，静态/动画 WebP 均可用） |
| 打包 | `packageUberJarForCurrentOS` + `jpackage --type app-image`（免安装，自带 runtime） |
| 核心算法 | `core/` 下源码从安卓版零改动复用，仅用薄 shim 顶替 Android API |

---

## 六、版本沿革

| 版本 | 主题 |
| --- | --- |
| **1.6.14** | **二维码传文件回归（仅安卓）**：工具栏面具图标左侧新增常驻二维码入口，内嵌 Decimen Optical Transfer v0.5.3 独立页面，屏幕→摄像头喷泉码传任意文件（≤64 MB），全程离线、无需网络/配对；支持一键发送当前转换结果、收到后直接导入转换器 |
| **1.6.13** | **全端图像旋转**：Android / Windows 桌面 / 网页三端主界面均支持源图顺时针 90° 步进旋转，旋转参与转换、导出方向一致；网页文本预览改真·虚拟滚动 |
| **1.6.12** | **HTML 文本预览加载提速**：颜色串 RLE 压缩（大图体积降 5–40×）、WebView 壳只建一次 + 数据增量注入，切背景不再重建文档；修字号回归导致的图变扁 |
| **1.6.11** | **三端缩放记忆 + 网页版 PWA + 文字结果面板缩放**：换图/重启保持上次缩放倍数（复位才回 1×）；网页可装到主屏离线用；文字结果弹窗可缩放字号 |
| **1.6.10** | **修相册选图读不出来**：photo picker 返回的 Uri 在少数机型上 `ENOENT`，补读媒体权限激活 MediaStore 兜底；选图链路闭环 |
| **1.6.9**（含 PC 版） | **文本导入自动识别风格**（TXT/ASP 埋风格标记，导入自动切纯字符/16色/真彩）；**文本预览改 HTML 虚拟滚动**（可选中复制、10 万字符流畅、字号自适应看全图）；**全局预览背景四选一**（报纸白底其余黑底）；**最大缩放 16×**。同期新增 **Windows 桌面版**（Compose Desktop，功能对齐 + 手机端同款深色 UI） |
| **1.6.7** | **修「字符宽度拉大就变扁 / 拉太高直接崩」**：超预算时列与行**等比缩小**（原来只砍行数，纵向比例塌掉 76%）；`coerceIn` 空区间崩溃修掉；「原始大小」按钮改为自动取**最大可用列数** |
| **1.6.6** | **输出格式加 GIF**（手写 GIF89a 编码器）；**伪装面板新增「幻影坦克」**（一张静态 PNG 藏两图，QQ 不转码），原来的双帧动画 WebP 保留可切换 |
| **1.6.5** | **新增「伪装图片」功能**（面具按钮）：选两张图生成两帧动画 WebP，预览一张、点开另一张；预设风格里「彩色」与「全彩色块」换位 |
| **1.6.3** | **新增 Mod 系统**：彩虹色算法、中文字符表、导入自定义 .json（整表替换 + 单字符替换）；「不抖动」按钮简化、中间色说明补长按提示 |
| **1.6.2** | **抖动算法 3→14 种**：4 族按钮 + 长按选算法（Bayer 多尺寸 / 聚点半色调 / Atkinson / Stucki / Burkes / Sierra Lite / JJN / 蓝噪声 / 白噪声）；关于加源码地址、菜单加「检测更新」开关（新增 INTERNET 权限，默认关闭） |
| **1.6.1** | **修 3 个真机 UI 问题**：Toolbar 标题截断、底部按钮换行、切语言 Toast 滞后一档 |
| **1.6.0** | **设置里加「输出图片格式」**（PNG / JPG / BMP）。存图、分享、批量保存共用同一项 |
| **1.5.0** | **新增日文界面**（第 3 门语言）。只多了语言，**转换算法一点没动** |
| **1.4.5** | 修「点拍照 → 选图 → 回来还是『还没有图片』」（三重静默失效叠加） |
| **1.4.4** | 修「放大后一挪动就跳回左上角」（`OverScroller.fling()` 起始位置写成 `0, 0`） |
| **1.4.3** | 预览区双指缩放（自写 `ZoomPaneLayout` 顶掉 `ScrollView`） |
| **1.4.2** | 批量页补「文件浏览器」入口（SAF 多选），整批失败时给换道出口 |
| **1.4.1** | 修「系统相册选的图读不出来（ENOENT）」——改成选图时读一次、之后只读本地 |
| **1.4.0** | 修文字结果闪退与预览着色 OOM；宽度上限 256→1024；新增 PC-98 画风 |
| **1.3.0** | 「只保留色块」开关；顺手修掉浪费 PC-98 色位的量化 bug |
| **1.2.0** | txt 真彩：ANSI 24 位真彩 + PC-98 16 色 |
| **1.1.x** | 双向打通（文字导出/导入）；修彩色风格与语言两个叠加 bug |
| **1.0.x** | 独立成 App；加错误取证；修 `ENOENT` 与界面固定中文 |

每版的根因、改法与验证见 `AsciiConverterApp/deliver/更新说明-*.md`。

---

## 七、参考与致谢

- **[Tans5/tAsciiArtPlayer](https://github.com/Tans5/tAsciiArtPlayer)** — Apache License 2.0。
  本项目的字符画算法（BT.601 亮度 + 92 级字符表）与部分资源移植自该项目；
  `repo/`、`lib-ref/` 与 `deliver/image-ascii-support.patch` 均与其相关。
  **详细署名与许可条款见根目录 [`NOTICE`](NOTICE)。** 本项目与 Tans5 无隶属或背书关系。

- **[TankFactory/Mirage_Colored](https://github.com/TankFactory/Mirage_Colored)** — MIT License。
  「全彩幻影坦克」的生成算法移植自该项目（`core/MirageTank.kt`），
  参数含义、默认值与数值语义均与原实现对齐。

- **[bashalarmistalt/decimen-optical-transfer](https://github.com/bashalarmistalt/decimen-optical-transfer)** — **AGPL-3.0-or-later**（自 v0.4.0 起）。
  安卓版 1.6.14 起在 `AsciiConverterApp/app/src/main/assets/decimen/` 内嵌 v0.5.3 的
  `sender.html` / `receiver.html` 独立构建（未修改），提供离线二维码文件传输；
  `LICENSE`、`NOTICE` 与 `README.txt` 同目录随包分发，完整对应源码见上游 v0.5.3 标签。

## 八、许可

- 本项目原创部分（`AsciiConverterApp/`、校验脚本、文档等）：**MIT**，见 [`LICENSE`](LICENSE)
- 第三方部分（`repo/`、`lib-ref/`、`deliver/image-ascii-support.patch`）：**Apache License 2.0**，见 [`NOTICE`](NOTICE)
- 幻影坦克算法（`core/MirageTank.kt`）：来自 Mirage_Colored，**MIT License**（见上方致谢）
- 二维码文件传输（`AsciiConverterApp/app/src/main/assets/decimen/`）：来自 Decimen Optical Transfer v0.5.3，**AGPL-3.0-or-later**（见上方致谢与目录内 `LICENSE`/`NOTICE`）

## 免责声明

代码按「原样」提供，不附带任何担保。安装第三方来源的 APK 存在风险，请自行判断。
App 的图片处理全程本地完成、不上传任何图片；「检测更新」开关默认关闭，开启后仅访问 GitHub Releases API。
请仍以你自己手机上的实际行为为准。

---

## 九、更新日志

### 1.6.14（versionCode 31）

- **二维码传文件（仅安卓端）**：工具栏在面具图标左侧新增常驻二维码入口，内嵌
  [Decimen Optical Transfer v0.5.3](https://github.com/bashalarmistalt/decimen-optical-transfer)
  的独立发送/接收页面（`AGPL-3.0-or-later`），替代早期自研喷泉二维码实现：
  - 屏幕→摄像头喷泉码传任意文件（≤64 MB）、SHA-256 校验、无需网络/配对/额外 App；
    通过 WebView 虚拟 HTTPS 源加载本地 assets，全程离线且满足相机安全上下文要求。
  - 面板分「传文件 / 收文件」；发送可手动选任意文件，也可一键「发送当前结果」
    （把当前字符画图片缓存注入发送页 `#cfg-file` 直接开始编码）。
  - 接收成功后自动经 JS 桥写入 `Downloads/AsciiConverter` 并按类型处理：图片自动载入转换器、
    TXT/ASP 与纯文本自动导入文字链路、其余格式仅保存不导入（toast 提示文件名）。
  - 「更多选项」新增 **二维码传其他文件：开/关** 开关，默认关闭：发送端隐藏任意文件选择器
    （只能发当前显示的图）；开启后可选择任意文件发送。
  - **方块式显示区**：二维码 / 摄像头画面都在面板内的 440dp 方块区域显示，与图片伪装面板同款；发送时白色二维码底板铺满整个方块，发送/接收各有状态标签。
  - **发送设置与导出动画均位于「发送当前结果」上方**（可折叠）：
    - **传输设置（发送）**：发送帧率（10–60）、每帧字节数（500–2953）、纠错级别（L/M/Q/H）、
      布局（1/2/4/6 个码）、显示尺寸（300–1200 px）五项，改后立即生效并持久化。
    - **导出动画**：格式（APNG / PNG 序列 ZIP）、导出帧率（5–60）、模块缩放（1×/2×/4×/8×）、
      循环次数（1–5），点「导出动画」生成循环动画文件并保存到 `Downloads/AsciiConverter`。
  - **接收设置**：「切换摄像头」下拉枚举 WebView 可见的逻辑摄像头（前置/后置），可即时切换；
    捕获宽度提到 1920、帧率降到 30，摄像头就绪后主动申请连续对焦（`focusMode:'continuous'`），
    并对不上报对焦能力的 WebView 兜底；点击方块可全屏放大扫码（BottomSheet 自身全屏，WebView 不换窗口、相机不中断）。
    注：Android WebView 只暴露前/后两个逻辑摄像头，物理多摄（广角/长焦等）由系统自动选择，普通 App 无法单独指定。
  - **图像旋转入口从工具栏移入样式面板**：样式面板显示当前角度并提供复位按钮，三语言同步。
  - 清理早期自研实现的残留代码与三语言字符串（`QR_FPS`/`QR_ECC`、视频保存等），
    三语言补齐新入口与 AGPL 第三方声明。

### 1.6.13（versionCode 30）

- **全端图像旋转（90° 步进，作用于源图）**：三端主界面各加一个旋转按钮，单击顺时针旋转 90°（0→90→180→270→0），换图 / 导入文字自动归零。旋转在 EXIF 自动转正之后、字符画转换之前应用，因此**字符画内容与导出结果方向一致**，不是只转显示。
  - 手机端：工具栏旋转图标 + 溢出菜单「旋转复位」，补中/英/日三语言文案。
  - 桌面端：状态行「↻ 旋转」按钮，显示当前角度；AWT 像素级象限变换，无插值。
  - 网页端：预览工具栏「↻」按钮，canvas 像素精确旋转；`rotateCanvas` 与点击链路均经 CDP 实测通过。
- 同步纳入上一轮网页端文本预览的真·虚拟滚动改造（1200×700 大网格首屏仅建 81/700 行）。

### 1.6.12（versionCode 29）

- **HTML 文本预览加载提速**（`HtmlPreview.kt` + `MainActivity.kt`）：
  - **颜色串 RLE 压缩**：每行颜色从「每字符 6 位 hex」改为游程编码（连续同色合并为「色值+计数」，>4095 拆分多条）；异色回退 raw，保证最坏情况只多 1 字节、绝不膨胀。1200×700 大网格颜色数据 504 万→12.6 万字符（**40×**）。JS 侧按游程直接建 span，省掉旧版逐字符 substr 比较。
  - **WebView 壳只建一次 + 增量注入**：HTML/CSS/viewer JS 静态壳在启动时 `loadDataWithBaseURL` 一次；数据用 `evaluateJavascript(__setData)` 注入，配 `WebViewClient.onPageFinished` 屏障 + `pendingHtmlBg/Data` 暂存解决加载竞态。**切背景在文本模式下只注入一条 CSS**（颜色来自已生成 grid、与背景无关），不再重转、不再重建 DOM。
  - 编译期发现并修复一个回归 bug：重构时漏写 `#content` 的 `font-size` 赋值，导致行文字退回默认 16px 而测宽探针按 domFont 计算 → 图被撑扁；修复后真实字号与探针严格一致，真机确认比例恢复正常。
  - 验证：Chrome CDP 逐 span 比对颜色、RLE/raw 双路径、背景切换 DOM 不变、放大后虚拟滚动（700 行→13 行）全部通过；已真机装机确认比例正常。
- **网页端文本预览改真·虚拟滚动**（`js/ui/textpreview.js`）：原来是把所有行的 span 分片一次性建完、常驻 DOM（大图放大后几十万节点）；现改为只建视口内行（+ 上下各 6 行缓冲），滚动 / 缩放时增量增删行节点，`sizer` 撑开完整滚动范围、`content` 继续用 `transform:scale` 缩放，行按逻辑坐标绝对定位保证 1:1 比例。1200×700 大网格首屏只建 81 行（原需 700 行），放大 4× 后收敛到 32 行；实测比例、颜色、滚动窗口更新全部通过。可选中复制、同色 span 合并、Ctrl+滚轮缩放均保留。

### 1.6.11（versionCode 28）

- **三端缩放倍数记忆**：换图 / 重启后不再固定回 1×，直接恢复上次放大的倍数；想回到 1× 点复位角标（会把 1× 写回记忆）。三端一致：Android `AppPrefs`、Desktop `DesktopPrefs`（java.util.prefs）、Web `localStorage`（隐私模式静默降级）。
- **文字结果弹窗加字号缩放**：以"刚好铺满"的自动字号为 1×，−/+ 按 1.25 倍步进（0.25×–8×），⟲ 复位；只改 TextView 字号，保持可选中复制，无需重排测量规则（原待办）。
- **网页版 PWA 化**：新增 `manifest.json` + Service Worker + 点阵 A 图标（与 App 启动图标同款视觉），可"添加到主屏幕"、离线打开；SW 预缓存 23 项静态资源，导航 network-first、静态资源 stale-while-revalidate，部署在 `/ascii-image-converter/` 子路径下用相对 scope。CDP 实测：SW active、离线重开保留 7 预设。

### 1.6.10（versionCode 27）

- **修相册选图在少数机型上读不出来**：photo picker 返回的 `content://media/picker/...` Uri
  临时文件通道在一加 13（ColorOS / Android 15）等机型上 `ENOENT`，原先的 `MediaStore` 兜底
  因缺读权限抛 `SecurityException` 而失效；1.6.10 按系统版本分级申请
  `READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` / `READ_EXTERNAL_STORAGE(maxSdkVersion=32)`，
  仅在兜底路径触发时弹窗，正常选图不受影响
- 已在真机验证：手机选图链路闭环

### 桌面版 1.6.13 同步（对应 v1.6.13 Release 的 PC zip）

- **源图旋转 90°**：状态行「↻ 旋转」按钮，显示当前角度，AWT 像素级象限变换；同步纳入缩放倍数记忆。

### 桌面版 1.0.0（对齐安卓 1.6.9）

- 新增 **Windows 桌面版**（`AsciiConverterDesktop/`，Compose Desktop + Material 3），双击 exe 免安装运行、自带 JRE、完全离线
- 功能对齐手机端：7 预设 + 全套参数、伪装修复（动画 WebP + 幻影坦克）、批量转换、文本导入自动识别、ASP 导出、WebP 输出、预览背景四选一、图片 16× 缩放、可选中复制的虚拟滚动文本预览
- UI 按手机端同款深色样式重做：背景 #141A22 / 终端绿 #22C55E / 选中芯片暗绿底浅绿字 / 未选中紫灰底 #4A4458
- WebP 编码用 `webp-imageio`（native libwebp），自测验证静态 + 动画 WebP 均可正常编码

### 1.6.9

- **文本导入自动识别风格**：导出 TXT/ASP 时埋入风格标记，重新导入自动识别纯字符 / 16 色 / 真彩并切换对应视觉预设；标记缺失时按内容推断兜底
- **文本预览改 HTML 虚拟滚动**：从压缩的 TextView 改为可选中复制的 DOM 文本渲染，支持 10 万字符流畅滚动、字号自适应默认看全图
- **全局预览背景四选一**（纯黑 / 深黑 / 白 / 透明棋盘格）：报纸预设默认白底，其余默认纯黑；图片与文本预览共用
- **最大缩放倍数 16×**

### 1.6.8

- 新增 **ASP 格式导出**（`.asp`），正文继承风格标记
- 文本预览背景切换、字号适配等 HTML 预览首版改造

### 1.6.7
- **修「字符宽度拉大 → 画面变扁」**：格子总数超内存预算时，原来只砍行数（列数 2160 的竖图行数被砍到 694，纵向比例偏差 **76%**）；改成**列与行一起等比缩小**，长宽比始终与原图一致
- **修崩溃**：`coerceIn(列数, 2160)` 在列数超过输出宽度上限时抛 `IllegalArgumentException`（"maximum 2160 is less than minimum 2194"），改成不会越界的写法
- **「原始大小」按钮**改为自动取**最大可用列数** = min(原图像素宽, 内存预算允许的列数)——超过原图像素宽后每格不足 1 像素，画面只会糊
- 字符宽度滑杆拖过上限时给出提示（原来只会让人以为"图被压扁了"）

### 1.6.6
- 输出图片格式新增 **GIF**（手写 GIF89a 编码器：median-cut 256 色 + Floyd-Steinberg 抖动 + LZW；LZW 口径经 Pillow 金标准对拍验证）
- 伪装面板新增 **幻影坦克**模式：一张静态 PNG 里 RGB 通道放里图、alpha 通道放表图，5 个参数可调、输出/白底/黑底三态预览
- 长按「选择外显图 / 选择表图」可按隐藏图比例**自动生成白底引导页**（正中一行"点开看原图"）
- 伪装输出改回 **动画 WebP**（与最初的样本格式一致），并明确提示：QQ 需用「文件」方式发送才保得住两帧

### 1.6.5
- 新增 **伪装图片**功能（工具栏面具按钮）：两张图 → 两帧动画 WebP
- 预设风格里「彩色」与「全彩色块」换位

### 1.6.4
- 新增 **`.asp` 高压缩字符画格式**（导出 / 导入），规范见 [`docs/ASP_FORMAT.md`](docs/ASP_FORMAT.md)
- 样式面板新增 **「原始大小」**：一键把字符宽度设为原图像素宽（1 字符 = 1 像素）
- 文字结果面板：大文本预览改为截断渲染，打开不再卡顿
- 检测更新默认开启，菜单标题直接显示「检测更新开 / 关」
- 移除喷泉二维码文件传输、相机扫码与 zxing 依赖（APK 1.75 MB → 1.62 MB）

### 1.6.3
- 抖动算法扩至 14 种，新增 Mod 系统与启动检测更新

### 1.6.1
- 修复 Toolbar 截断、底部按钮换行、语言切换 Toast 滞后
