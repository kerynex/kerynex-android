# Kerynex Android 工程约定

## 交互设计原则

静止时具有空间层次，运动时具有物理直觉，变化时具有视觉连续性。

- 保持 Kerynex 品牌、明暗配色和跨端一致性。页面按需管理自己的顶栏，避免全局共享唯一 Actionbar。
- 启动优先展示可交互的首屏。非关键初始化延迟到首帧后、空闲时或首次使用时，磁盘与网络操作在后台执行。
- 聊天列表按会话恢复消息及其视觉偏移，阅读历史时避免新消息抢占位置。软键盘和表情面板使用同一个底部占位。

## 实现

- Android 表现层采用 MVP、lib_ktv 的 VirtualActivity 和纯 Kotlin View 布局，优先于全局 MVVM 与 DataBinding 约定。不引入 Compose、XML 布局或页面 ViewModel。
- 延续 Client_Android 的编码风格。按模块组织，使用两空格缩进，Presenter 管理状态和业务，页面管理控件与生命周期。应用命名空间为 io.github.kerynex.android。
- 仅在可见期间订阅界面事件，关闭页面时清理异步任务、监听、输入法、图片和播放器。页面跳转及异步结果校验当前页面与账号。
- 沿用 Hilt、Room、WorkManager、Protobuf 和 Connect。代码标识符与注释使用英文，界面文案同步提供中英文资源。
- 新增依赖同步核对运行时归档及第三方声明。设备测试使用独立模拟器。编译和提交遵照用户授权。
