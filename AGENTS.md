# 工作环境约定（每次会话开始必读）

本文件记录本机固定环境信息。每次开始任务前先读取本文件，按下列约定直接使用，不要重复询问。

## 1. ADB 工具

- 目录：`C:\Users\Administrator\Desktop\工具\Release`
- 可执行文件：`C:\Users\Administrator\Desktop\工具\Release\adb.exe`
- 版本：Android Debug Bridge 1.0.41（platform-tools 35.0.2）
- 常用命令：
  ```cmd
  "C:\Users\Administrator\Desktop\工具\Release\adb.exe" devices
  "C:\Users\Administrator\Desktop\工具\Release\adb.exe" connect 192.168.1.37:5555
  "C:\Users\Administrator\Desktop\工具\Release\adb.exe" -s 192.168.1.37:5555 logcat
  ```

## 2. 真机

- 设备 IP：`192.168.1.37`（局域网真机，通过 adb 无线/网络连接调试）
- 连接前先确认 `adb devices` 中已出现该设备；端口以实际 adb 端口为准，默认按 `5555` 尝试。

## 3. 反编译工具

- 目录：`G:\git\tvbox\rea`（REA 反编译工具集）
- 使用前先加载环境：
  ```cmd
  cd /d G:\git\tvbox\rea
  call env.cmd
  ```
  PowerShell：`. .\env.ps1`
- 已装工具与用途（详见 `G:\git\tvbox\rea\README.md`）：
  - JADX 1.5.6：APK/DEX → Java（`jadx` / `jadx-gui`）
  - apktool 3.0.3：APK 资源解码/重打包（`apktool`，已全局可用）
  - Ghidra 12.1.4：原生程序反编译（`analyzeHeadless` / `ghidraRun`）
  - WABT 1.0.42：WebAssembly（`wasm2wat` 等）
  - jadx-headless-mcp 0.7.1：REA Android MCP 桥
  - Wireshark 4.6.9：pcap 分析（tshark/capinfos）
  - GNU objdump 2.47、Rizin 0.9.1：静态反汇编交叉验证
  - JDK 26.0.1（`G:\jdk`）：上述 Java 工具运行时
- **缺工具时的处理**：先用现有工具尝试；确认没有合适工具后，到 GitHub 搜索并下载对应工具（国内镜像优先：npmmirror、gh-proxy.com、TUNA），安装到 `G:\git\tvbox\rea\tools` 并在 `env.cmd` / `env.ps1` 中补 PATH，同时更新 `rea\README.md` 的工具表。

## 4. 订阅地址

- TVBox 订阅：`https://fastly.jsdelivr.net/gh/yoursmile66/TVBox@main/XC.json`
- 该地址为加密订阅，解密参考：`TVBox加密订阅解密说明.md`、`tvbox_decrypt.php`、`tools_decode_xc.py`。

## 5. 项目背景

- 本仓库：`G:\git\tvbox`（TVBox 客户端 Android 工程，Kotlin + Gradle）
- 关键文档：`README.md`、`CHANGELOG.md`、`PENDING_ITEMS.md`、`代码审查与改进建议报告.md`、`spider-generator-design.md`
