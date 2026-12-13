# Buds Assistant / 耳机助手

Android 原生 Kotlin + Jetpack Compose MVP，版本 0.1.0。

- 读取 AudioManager 音频输入/输出设备列表。
- 显示系统通信设备路由。
- 申请麦克风和蓝牙连接权限。
- 尝试通过 setCommunicationDevice 请求蓝牙通信路由。
- AudioRecord + AudioTrack 实现基础实时耳返。
- 提供基础诊断说明。

限制：普通第三方应用不能控制其他应用的私有通话麦克风路由或读取其通话音频。耳返需要耳机提供 HFP/SCO 或 BLE Audio 通信端点；A2DP 媒体输出本身不提供麦克风。延迟受耳机、编解码和系统音频栈影响。本版本不含 AI 降噪、声纹识别或真实声学延迟测量。

尚未在 iQOO Neo9S Pro / ROSE EarFeel i7 实机完成验收。
