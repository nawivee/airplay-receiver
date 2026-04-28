# AirCast Receiver

将任何 Android 设备变成 AirPlay 屏幕镜像接收器。

打开应用，配置设备名称，点击"开始接收"，然后通过 AirPlay 菜单将 iPhone、iPad 或 Mac 屏幕投射到这台设备上。

## 系统要求

- Android 5.0+ (API 21)
- 与 Apple 设备连接同一 Wi-Fi 网络

## 编译

需要安装 Android Studio 及 NDK。

```bash
./gradlew assembleDebug
# APK 生成位置 → app/build/outputs/apk/debug/app-debug.apk
```

## 使用方法

1. 在 Android 设备上安装应用
2. 打开应用，进入主界面
3. 设置你希望显示的设备名称（该名称将出现在 AirPlay 菜单中）
4. 点击「开始接收」
5. iPhone/iPad：打开控制中心 → 屏幕镜像 → 选择你的设备
6. Mac：点击菜单栏的屏幕镜像图标 → 选择你的设备

设备名称可随时在主界面修改，下次开始接收时生效。接收过程中应用将保持在前台运行。

## 功能介绍

- **可自定义设备名称** — 设置任意名称，显示在 AirPlay 设备列表中
- **自定义端口** — 可修改 RTSP 端口（默认 7000）
- **屏幕旋转** — 自动跟随设备方向旋转
- **断连检测** — Apple 设备停止投屏后自动返回主界面
- **屏幕常亮选项** — 可选择投屏时保持屏幕常亮

## 常见问题

**Q: 找不到设备？**
A: 确保两台设备连接同一 Wi-Fi，且路由器未开启 AP 隔离（客户端隔离）。

**Q: 连接后画面卡顿？**
A: 确保两台设备距离路由器较近，Wi-Fi 信号良好。5GHz Wi-Fi 效果优于 2.4GHz。

**Q: 可以同时接收多个设备的投屏吗？**
A: 目前不支持，同一时间只能接收一台设备的投屏。

**Q: 支持 AirPlay 2 吗？**
A: 目前仅支持 AirPlay 1（屏幕镜像），不支持 AirPlay 2 的 HomeKit 配对和加密。

## 技术架构

基于 [UxPlay](https://github.com/antimof/UxPlay) 实现 AirPlay 协议（RTSP 服务器、RTP 解复用、加密）。Native 层通过 JNI 与 Kotlin 层桥接。视频使用 `MediaCodec` 解码并渲染到 `SurfaceView`，音频使用 `MediaCodec` 解码并通过 `AudioTrack` 播放。mDNS 广播使用 Android `NsdManager`。

## 免责声明

本项目由 AI 辅助开发。目标是在 Apple 和 Android 生态系统之间搭建桥梁，让任何 Apple 设备都能将屏幕投射到个人投影仪或电视盒子上。

## 许可证

UxPlay 基于 GPLv3 许可。
