# Encrypted LAN Chat · 局域网加密通信系统

[![Java CI](https://github.com/Escapeeeeeeeee/encrypted-lan-chat/actions/workflows/ci.yml/badge.svg)](https://github.com/Escapeeeeeeeee/encrypted-lan-chat/actions/workflows/ci.yml)

这是我独立开发的多客户端加密通信系统。客户端可选 **RSA 或 ECIES** 两种非对称加密方案，用 **SHA-256** 校验解密后的原文完整性，并可用 **DSA** 对消息体签名。服务端通过 Java 21 虚拟线程管理 TCP 会话，按连接分发消息，无须接触解密密钥。

## 从原文到加密消息帧

[![客户端加密和签名、服务端按连接广播、接收端验签解密及摘要校验](docs/message-flow.svg)](docs/message-flow.svg)

1. **加密与摘要。** 发送端将原文编码为 UTF-8，用 RSA 公钥或椭圆曲线方案 ECIES（界面标为 ECC）加密，同时对原文字节计算 SHA-256 摘要。
2. **封装与签名。** 模式标记、Base64 编码的密文、`SHA256:` 标记和 Base64 编码的摘要共同组成消息体。开启签名时，客户端对这个完整消息体执行 `SHA256withDSA`，追加 `DSA_sign:` 和编码后的签名，每帧占一行。
3. **转发与接收。** 服务端在帧前附加发送者昵称，分发到其他在线会话的队列。接收端分离昵称，若有签名则先验签，再按模式选用对应私钥解密，重新计算原文摘要并比对。

摘要比对检查解密结果与随帧发送的摘要是否一致。可选的 DSA 签名覆盖模式、密文和摘要。服务端后来附加的昵称不在签名范围内。

## 并发广播与会话管理

**连接接入。** 服务端接受一条 TCP 连接后，将握手交给虚拟线程。即使第一个客户端还没提交昵称，服务端仍可接入其他客户端。握手阶段的套接字读取超时为 15 秒。

**广播与写出。** 服务端在同一把锁下处理昵称变更、会话移除和广播入队。网络写出由各会话的独立线程执行。每条连接最多缓存 256 条待发消息。如果某个接收端持续跟不上，队列满时服务端断开该连接。

**命令与正文。** 同一条 TCP 连接承载聊天消息和控制命令。对于用户输入的 `/exit` 或带换行符的正文，客户端先用 Base64 封装为单行消息帧，再由接收端还原。Base64 只用于保持消息边界，内容仍属明文。

## 构建与运行

准备 JDK 21、Maven 3.9 和桌面环境。进入项目根目录执行构建。

```sh
mvn verify
```

构建会运行测试，并把应用和运行时依赖分别写入 `target/encrypted-lan-chat.jar` 和 `target/lib/`。移动应用时请保留这两个文件位置的相对关系。

在同一目录打开三个终端，先启动服务端，再分两次启动客户端。每个窗口选择一个不同的昵称。

```sh
# 终端 1
java -jar target/encrypted-lan-chat.jar server

# 终端 2
java -jar target/encrypted-lan-chat.jar client

# 终端 3
java -jar target/encrypted-lan-chat.jar client
```

默认地址为 `127.0.0.1`，端口为 `9999`。若端口已占用，可在三条命令的角色名后统一加上 `127.0.0.1 10001`。运行 `java -jar target/encrypted-lan-chat.jar --help` 查看完整参数。

## 验证一次签名消息

1. 在客户端 A 选择 **RSA**，点击 **生成密钥**。若已经生成过，请点击 **加载密钥**。程序不会覆盖已有密钥目录。
2. 在客户端 B 选择相同模式，点击 **加载密钥**。两个窗口都应显示“已加载 RSA”。
3. 在 A 输入一条短消息，点击 **加密预览**。此时输入框锁定，可通过 **还原明文** 回到编辑状态。
4. 在密文预览状态勾选 **DSA 签名**，点击 **发送密文**。B 的左栏会显示消息帧，右栏会显示解密结果以及 SHA-256 和 DSA 的校验状态。
5. 切换到 **ECC**，重复上述步骤可演示 ECIES。每种模式单独管理密钥，切换后需要重新加载。

加密预览最多接受 116 个 UTF-8 字节。直接点击 **发送明文** 会弹出确认框。明文也可附加签名。点击 **改名** 或 **在线用户** 可以观察服务端会话变化。

## 代码导航

本版合并了原有的多个客户端入口，消息帧统一使用 UTF-8，并采用 SHA-256 比对摘要。新版协议与早期版本不互通，请使用同一版本的服务端和客户端。

| 模块 | 职责 |
| --- | --- |
| [服务端](src/main/java/chat/net/ChatServer.java) | 接入客户端，校验昵称，维护会话表，广播消息并在连接终止时清理会话。 |
| [客户端](src/main/java/chat/net/ChatClient.java) | 建立 TCP 连接，完成握手，按行读写消息帧和控制命令。 |
| [消息处理](src/main/java/chat/crypto/MessageCodec.java) | 封装 RSA 或 ECIES 密文与 SHA-256 摘要，可选用 DSA 签署消息体。 |
| [密钥管理](src/main/java/chat/crypto/DemoKeys.java) | 通过 JCA 与 [Bouncy Castle](https://www.bouncycastle.org/download/bouncy-castle-java/) 生成、保存和加载本地 PEM 文件。 |
| [桌面界面](src/main/java/chat/ui) | 在后台执行网络及密钥操作，由 Swing 事件线程更新输入状态、收发记录和校验结果。 |

## 使用边界

当前版本默认监听回环地址，多个客户端共用一套密钥。签名校验无法证明昵称归属，系统未实现独立身份认证、会话密钥协商或传输层保护。明文模式的正文、昵称及部分元数据在传输中可见。请仅使用非敏感内容，避免将服务暴露到公网。

演示密钥位于工作目录下的 `keys/RSA/` 或 `keys/ECC/`。私钥以未加密的 PEM 文件保存在本地，请勿分发或提交。只有点击 **导出事件日志** 才会在 `logs/` 下保存事件，包括时间、昵称与操作，不保存消息正文。上述目录已由 `.gitignore` 排除。

## 自动化测试

```sh
mvn test
```

7 项测试通过本机 TCP 回环连接运行。以下场景可以直接从测试代码复现。

| 场景 | 测试如何判断行为正确 |
| --- | --- |
| [并发广播](src/test/java/chat/ChatFlowTest.java) | 甲、乙同时各发 50 条消息。丙读取 100 条，允许两个来源交错到达，逐条核对每个来源的序号是否从 0 连续递增至 49。 |
| [会话管理](src/test/java/chat/ChatFlowTest.java) | 一条连接未完成握手时，另一客户端仍可登录。重名会被拒绝，改名和断开后在线名单与通知一致。 |
| [消息往返](src/test/java/chat/ChatFlowTest.java) | 还原含协议保留字、换行和中文的消息，分别验证 RSA 与 ECIES 模式下的签名收发。 |
| [桌面交互](src/test/java/chat/ClientPanelTest.java) | 验证预览与还原、发送后输入框恢复可编辑、接收端显示原文和两项校验结果。 |

测试由 JUnit 创建临时目录存放本次生成的密钥，可在无桌面环境中运行。[GitHub Actions](.github/workflows/ci.yml) 对推送和拉取请求执行 Maven 验证及 JAR 启动参数检查。
