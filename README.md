# ADB 设备管家 (ADBPad)
https://drive.google.com/file/d/1BtfZGX0x2UIOezorDfUTK50l1QoOO7yW/view
在手机/平板上通过 WiFi ADB 管理同一局域网内的其他安卓设备:查看设备信息、管理应用(安装/更新/卸载/停用等)、文件传输、截屏、遥控、日志等。最低支持 **Android 5.0 (API 21)**。

## 功能

- **连接**(设置页):输入 IP + 端口连接、**扫描附近设备**(并发探测局域网 5555 端口并校验 ADB 握手)、已保存设备列表、断开
- **主页**:连接状态、设备信息(型号/系统/CPU/内存/存储/屏幕/电池/IP/内核/指纹)、全部操作入口
- **应用管理**:列表与搜索(可含系统应用)、本地 APK 安装(带进度)、覆盖更新、卸载(可保留数据、可对系统应用做用户 0 卸载)、停用/启用、暂停/恢复、清除数据、强制停止、导出 APK、权限一览
- **文件管理**:浏览、上传、下载、重命名、删除、新建文件夹
- **工具**:截屏预览(可保存)、按键与输入遥控(文本/按键/点击/滑动)、电源控制(重启/Recovery/Bootloader/关机/屏幕常亮)、显示与亮度(分辨率/密度/亮度/旋转/熄屏/WiFi/数据)、实时日志、进程列表、性能监控、磁盘空间、电池详情、内存详情、网络状态
- **高级终端**:手动执行指令(进阶)

## 安装使用

1. 从 [Releases](../../releases) 下载 APK,安装到你的手机/平板(Android 5.0+)。
2. 被控设备需开启网络 ADB(5555 端口):
   - 电脑 USB 连接被控设备后执行一次 `adb tcpip 5555`;或
   - 部分设备开发者选项中有"网络 ADB / WiFi 调试"开关。
3. 首次连接时,被控设备屏幕会弹出 RSA 调试授权,点击"允许"即可(密钥保存在本应用私有目录,可随时在被控设备上撤销)。

## 常见问题

- **连接超时?** 部分老设备(如 Android 5.x 电视盒)同一时间只允许一个 ADB 客户端:请先断开其他电脑/工具与该设备的连接再试;另请确认 IP、端口与"网络调试"开关。
- **Android 11+ 的"无线调试"能用吗?** 随机端口的无线调试使用 TLS + SPAKE2 配对协议,本应用暂不支持;请在被控设备上用 USB 执行一次 `adb tcpip 5555` 后通过 5555 端口连接。
- **安装 APK 提示 INSTALL_FAILED_OLDER_SDK?** 目标 APK 的 minSdk 高于被控设备系统版本,属系统正常的兼容性拒绝。
- **应用列表为空?** v1.3 起已兼容 Android 5.x 的 `dumpsys package` 旧格式;如仍异常请反馈设备型号与系统版本。

## 构建

```bash
# 需要 JDK 17+ 与 Android SDK (compileSdk 34)
./gradlew assembleRelease
```

- 签名:仓库内置**公开的调试签名**(`app/debug.keystore.b64`,口令 android / 别名 androiddebugkey),构建时自动解码为 `debug.keystore`,保证所有构建产物签名一致、可直接覆盖安装。
- `app/src/main/res/mipmap-mdpi..xxxhdpi` 目录为作者构建环境的遗留占位文件(见 `.gitignore`),克隆后不存在,不影响构建;图标由 `mipmap-anydpi`(API 21-25)与 `mipmap-anydpi-v26`(自适应)提供。

## 技术实现

- 内置 ADB 协议栈(基于 [tananaev/adblib](https://github.com/tananaev/adblib),MIT,已内嵌源码):CNXN / AUTH(RSA 签名+公钥注册)/ OPEN / OKAY / WRTE / CLSE,`shell:` 与二进制安全的 `exec:` 多路复用
- 推送分块遵循设备上报的 maxData(老版 adbd 每包仅 4KB,超限会被设备直接断开),推送后校验大小再 `pm install`
- 应用列表:单次 `dumpsys package` 解析,兼容 Android 5.x ~ 14 多代输出格式(含旧式缩进包头与纯名称权限列表)
- 设备扫描:并发 TCP 连接 + CNXN 握手包校验,过滤误报
- 文件传输:`exec:cat` 流式推拉,无需设备端存储授权

## 许可证

[MIT](LICENSE) © 2026 Oblivion
