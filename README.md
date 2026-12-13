# 小窗探针（XiaoChuang TanZhen）

一个跑在 LSPosed 上的系统侧模块：让 vivo / iQOO OriginOS 的**自由小窗可以同时开多个**，不再把前一个自动缩成侧边小球。

> 仅供学习研究使用。仅限在本人拥有并已取得 Root 权限的设备上安装。本项目与 vivo 及其关联公司无任何关系。

- 作者：酷安 @ AAA国服第一暮蝶
- 实测机型：iQOO Neo7 竞速版（PD2232 / V2232A），Android 16 / SDK 36，OriginOS 16，KernelSU + LSPosed
- 当前版本：v3.7

---

## 一、它解决什么问题

OriginOS 的自由小窗有个限制：开第二个小窗时，前一个会被系统自动最小化成侧边悬浮球，多个窗口没法并排使用。

系统里做这件事的入口在 `vivo-services.jar`：

- `com.android.server.wm.VivoTaskDisplayAreaImpl#minimizeCurrentVisibleFreeformTaskIfNeed`
- `com.android.server.wm.VivoTaskDisplayAreaImpl#minimizeAllCurrentFreeformTask`
- `com.android.server.wm.VivoTaskDisplayAreaImpl#miniFreeformAllCurrentFreeformTask`

模块在 `android` 进程（system_server）里挂 Hook，命中这些方法时直接跳过执行，自动最小化就不会发生。小窗本身的并行能力、气球动画、顶栏功能键全部保留。

## 二、效果

| 行为 | 原系统 | 装模块 + 开关打开 |
| --- | --- | --- |
| 同时开多个自由小窗 | 只留一个，前一个缩球 | 两个、三个同时展开 |
| 拖到侧边变球 | 正常 | 正常 |
| 小窗顶栏（全屏/最小化/关闭）与小横条 | 有 | 有 |
| 关闭模块开关 | — | 完全恢复原样 |

## 三、安装

1. 手机已 Root（KernelSU / Magisk / APatch），并装好 LSPosed（API 93，1.8.x 及以上）
2. 安装 `小窗探针_v3.7_游戏双开不收.apk`（3.1 及更早缺 targetSdk，Android 14+ 全新安装会失败）
3. 在 LSPosed 里启用「小窗探针」，**作用域勾选两个**：`com.vivo.smartmultiwindow`（多任务）和 `android`（系统框架）
4. 重启手机（系统框架作用域必须重启才生效）
5. 打开「小窗探针」，点「系统拦」，按钮变蓝即已开启
6. 去桌面开两个小窗试一下

> 只勾「多任务」不够：真正执行收缩的是系统服务，必须勾「系统框架」。

## 四、面板说明

- **系统拦 / 关闭**：两个按钮，当前生效的那个显示为蓝色实心
- **状态卡**：root 授权、模块是否在线、版本、hook 条数、心跳与当前 mode
- **复制日志**：一键把状态摘要 + 原始 logcat 复制到剪贴板
- **精简日志**（v3.6 起）：只导出放行/跳过/提示/诊断四类关键事件，压到 300 字内，可直接贴私信反馈
- **刷新状态 / 清空日志**：常规操作

## 五、原理细节

1. **定位过程**：抓 logcat 后发现收缩由系统服务通过 binder 回调多任务 App 的 `x1.b.N0(WindowContainerToken, Bundle)`（action=27）触发，携带 `pendingMiniFreeForm=true`、`pendingScale=0.2777778`。改 App 侧事件内容无效，说明真正执行收缩的是系统侧。
2. **系统侧 Hook**：`VivoTaskDisplayAreaImpl` 的自动最小化方法入口直接 `setResult` 跳过；`fillFreeFormMinimizeTransitionInfo` 保持放行，气球动画的过渡数据照常提供。
3. **开关**：存在 `Settings.Global` 的 `iqmw_block`（0 关闭 / 1 精准拦 / 2 硬拦 / 3 系统拦，v3.x 面板只暴露 0 与 3），模块侧 300ms 缓存读取，切换即时生效。
4. **不改系统文件**：不修改 APK、不刷机、不动分区，只做运行时 Hook，关掉开关或卸载模块重启即恢复。

日志 TAG 为 `IQMW`，加载时会打印 `loaded v3.7 in <进程名>`。

## 六、版本变化（3.3 之后）

- v3.4：拦掉「操作全屏游戏时游戏小窗自动收起」的提示与收起调度（`ScreenObserverService#i`），并对本进程内带「游戏 + 小窗」字样的 Toast 做静默。
- v3.5：删除强制 `setPendingFreeformMiniWindowMode=false`。建窗口时尺寸与身份是两条路，只改身份会把「按迷你算的小尺寸」记成正常尺寸，表现为窗口迷你大小却按正常窗交互（点不放大、拖不动）。
- v3.6：面板新增「精简日志」，一键复制 300 字内的关键事件，方便私信反馈。
- v3.7：解决游戏双开时前一个被收回。同屏可见小窗上限 `getVivoFreeformTasksMaxShowNum` 抬到 3；源头让 `minimizeGameFreeformIfNeed` 直接返回不收；兜底在 `ATMS.miniMizeWindowVivoFreeformMode` 上按调用栈只拦「开第二个游戏」；另加 `minimiz*/moveFreeform*/removeTop/hide` 诊断日志。

## 七、已知情况

- 第二个窗口出现后，老窗口的顶栏可点击进入内容，可能误触。早期版本通过强制“迷你模式”规避，但那会吃掉顶栏三个功能键和小横条，v3.0 起改为优先保留完整外观。
- 依赖方法名。系统大版本升级后若 vivo 改名或挪位置，Hook 会挂空并打印失败日志，需要重新适配。
- 非 vivo / iQOO 机型安装后不会有任何作用。
- v3.3 修掉了强制 `setPendingLandscapeFreeformMode` 的问题：此前游戏想开横屏小窗会被改成竖屏，导致游戏画面异常。
- v3.1 及更早的包由 apktool 重打包，清单里缺 `uses-sdk`，在 Android 14 及以上全新安装会提示“安装应用与当前系统有兼容性问题”，v3.2 起已改用 aapt2 打包修复。

## 八、构建

工程是 apktool 结构（`AndroidManifest.xml` + `res/` + `assets/` + `src/` 里的 Java 源码），但**打包不要用 apktool**：它会把清单里的 `uses-sdk` 与 `versionCode/versionName` 丢掉，装到 Android 14 以上会报“安装应用与当前系统有兼容性问题”。用 aapt2 走正规流程：

```bash
BT=$ANDROID_HOME/build-tools/34.0.0
AJ=$ANDROID_HOME/platforms/android-34/android.jar

# 1. 编译 Java（需要 android.jar 与 Xposed 编译桩）
javac --release 8 -cp $AJ:xstub/out -d out $(find src -name "*.java")

# 2. 转 dex
java -cp dalvik-dx.jar com.android.dx.command.Main --dex --min-sdk-version=29 --output=classes.dex out

# 3. 编译资源并链接清单（自动带上 uses-sdk / versionCode）
$BT/aapt2 compile --dir res -o res.zip
$BT/aapt2 link -o base.apk --manifest AndroidManifest.xml -I $AJ -A assets res.zip

# 4. 塞入 classes.dex、对齐、签名
zip base.apk classes.dex
$BT/zipalign -p 4 base.apk aligned.apk
$BT/apksigner sign --ks ~/.android/debug.keystore aligned.apk
```

打完可以自查一眼：`aapt2 dump badging aligned.apk | head -3`，应看到 `versionCode=32`、`sdkVersion:'29'`、`targetSdkVersion:'34'`。

## 八、声明

- 免费发布，无广告、无内购、不联网、不收集任何数据
- 仅供个人学习研究，禁止倒卖、禁止二次打包商用，转载请注明作者
- 修改系统服务行为存在风险，请自行备份后再操作，因使用本模块导致的任何异常与损失由使用者自行承担
- 本项目与 vivo 及其关联公司无任何关系
