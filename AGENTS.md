# Kerynex Android 工程约定

## 交互设计原则

静止时具有空间层次，运动时具有物理直觉，变化时具有视觉连续性。

- 保持 Kerynex 品牌、明暗配色和跨端一致性。页面按需管理自己的顶栏，避免全局共享唯一 Actionbar。
- 启动优先展示可交互的首屏。非关键初始化延迟到首帧后、空闲时或首次使用时，磁盘与网络操作在后台执行。
- 聊天列表按会话恢复消息及其视觉偏移，阅读历史时避免新消息抢占位置。软键盘和表情面板使用同一个底部占位。
- 保留登录页现有的输入法避让方式。其它页面不随输入法弹出整体滚动或缩放，聊天页只在输入区处理键盘和表情面板的占位。

## 实现

- Android 表现层采用 MVP、继承 lib_ktv VirtualActivity 的 BaseActivity 和纯 Kotlin View 布局，优先于全局 MVVM 与 DataBinding 约定。不引入 Compose、XML 布局或页面 ViewModel。
- 延续 Client_Android 的编码风格。按模块组织，使用两空格缩进，Presenter 管理状态和业务，页面管理控件与生命周期。应用命名空间为 io.github.kerynex.android。
- 仅在可见期间订阅界面事件，关闭页面时清理异步任务、监听、输入法、图片和播放器。页面跳转及异步结果校验当前页面与账号。
- 由 LauncherActivity 承载页面栈。沿用 Hilt 和 WorkManager。通信与 SQLite 由 lib_core 的 Rust 核心处理，app 不得直接引用协议类型。代码标识符与注释使用英文，界面文案同步提供中英文资源。
- 新增依赖同步核对运行时归档及第三方声明。设备测试使用独立模拟器。编译和提交遵照用户授权。

- 只依赖仓库内的自研模块和可公开获取的工具及依赖。禁止引用 JHGK_LIBS、lib_common、Ripple 等外部私有工程、源码路径或本机产物。
- Kotlin 尺寸转换使用 Number.dpi 返回 Int、Number.dpf 返回 Float。禁止调用 dp(...)。控件尺寸、内外边距和字号的设计值只用偶数 dp、sp。系统测量值、动画插值和细线描边保留原精度。
- 列表统一使用 RecyclerListView，空态提供 Material Symbols 图标和本地化文案。耗时主按钮统一使用 ProgressButton。
- 输入框默认使用普通占位提示。仅登录页的手机号、邮箱和编辑资料页的昵称、个性签名输入框使用浮动提示。六位验证码保留独立分格输入。
- UI 文案统一提取到 strings.xml，同时维护中英文版本。协议键、配置键等非文案常量可保留字面值。语言切换保留宿主和页面栈。
