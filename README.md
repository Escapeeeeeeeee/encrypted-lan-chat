# Encrypted LAN Chat

[![Java CI](https://github.com/Escapeeeeeeeee/encrypted-lan-chat/actions/workflows/ci.yml/badge.svg)](https://github.com/Escapeeeeeeeee/encrypted-lan-chat/actions/workflows/ci.yml)

用两个 Java Swing 窗口观察一条消息从输入、加密、签名到 TCP 广播、解密和校验的全过程。客户端并排显示传输内容与解析结果，服务端显示在线人数和会话事件。

**适用范围**　本机通信实验。默认仅监听回环地址。两个客户端共用一套演示密钥，任何能读取这套密钥的客户端都能解密和签名，签名结果无法证明昵称归属。请使用虚构消息，勿用于传输敏感信息或部署到公网。

## 在本机运行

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

## 实现

本版合并了原有的多个客户端入口，消息帧统一使用 UTF-8，并采用 SHA-256 比对摘要。新版协议与早期版本不互通，请使用同一版本的服务端和客户端。

| 模块 | 职责 |
| --- | --- |
| [网络层](src/main/java/chat/net) | 使用 UTF-8 行协议和 Java 21 虚拟线程处理客户端连接。在线会话表统一管理昵称和连接，每个接收端使用独立的有界发送队列。 |
| [消息处理](src/main/java/chat/crypto/MessageCodec.java) | 客户端封装 RSA 或 ECIES 密文与 SHA-256 摘要，可选用 DSA 签署消息体。换行和协议保留字经编码后按单帧传输。 |
| [密钥管理](src/main/java/chat/crypto/DemoKeys.java) | 通过 JCA 与 [Bouncy Castle](https://www.bouncycastle.org/download/bouncy-castle-java/) 生成、保存和加载本地 PEM 文件。 |
| [桌面界面](src/main/java/chat/ui) | 在后台执行网络及密钥操作，由 Swing 事件线程更新输入状态、收发记录和校验结果。 |

服务端仅转发消息体，不需要加载密钥。明文、昵称以及部分元数据在传输中可见。摘要比对用于演示数据一致性。该实现没有提供独立身份认证、密钥协商或传输层保护。

演示密钥位于工作目录下的 `keys/RSA/` 或 `keys/ECC/`。私钥以未加密的 PEM 文件保存在本地，请勿分发或提交。只有点击 **导出事件日志** 才会在 `logs/` 下保存事件，包括时间、昵称与操作，不保存消息正文。上述目录已由 `.gitignore` 排除。

## 自动化测试

```sh
mvn test
```

- [ChatFlowTest](src/test/java/chat/ChatFlowTest.java) 在随机回环端口上验证登录、重名处理、改名、在线列表、并发消息顺序、异常断开、保留字和两种加密模式的签名收发。
- [ClientPanelTest](src/test/java/chat/ClientPanelTest.java) 在 Swing 事件线程上操作两个真实客户端面板，验证生成与加载密钥、预览与还原、签名发送和接收结果。

测试由 JUnit 创建临时目录存放本次生成的密钥，可在无桌面环境中运行。[GitHub Actions](.github/workflows/ci.yml) 对推送和拉取请求执行 Maven 验证及 JAR 启动参数检查。
