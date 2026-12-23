package chat;

import chat.crypto.DemoKeys;
import chat.crypto.MessageCodec;
import chat.net.ChatClient;
import chat.net.ChatServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static chat.crypto.MessageCodec.Check.PASSED;
import static org.junit.jupiter.api.Assertions.*;

class ChatFlowTest {
    private static final String HOST = "127.0.0.1";
    private ChatServer server;
    private FutureTask<Void> accept;

    @BeforeEach
    void startServer() throws Exception {
        server = new ChatServer(InetAddress.getByName(HOST), 0, (message, count) -> {});
        accept = new FutureTask<>(() -> {
            server.serve();
            return null;
        });
        Thread.startVirtualThread(accept);
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
        accept.get(5, TimeUnit.SECONDS);
    }

    private ChatClient client(String name) throws IOException {
        return new ChatClient(HOST, server.port(), name);
    }

    private static String receive(ChatClient client) throws Exception {
        var task = new FutureTask<>(client::read);
        Thread.startVirtualThread(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    @Test
    void loginRenameListBroadcastAndUnexpectedClose() throws Exception {
        try (var first = client("甲")) {
            try (var second = client("乙")) {
                assertEquals("Server:乙 已上线", receive(first));
                assertThrows(IOException.class, () -> client("甲"));
                first.rename("乙");
                assertTrue(receive(first).contains("昵称"));
                first.rename("丙");
                assertEquals(ChatClient.NAME_PREFIX + "丙", receive(first));
                assertEquals("Server:甲 改名为 丙", receive(second));
                second.send("/showuser");
                assertEquals("Server:在线用户 乙、丙", receive(second));
                first.send("你好: TCP");
                assertEquals("丙:你好: TCP", receive(second));
                second.send("收到");
                assertEquals("乙:收到", receive(first));
            }
            assertEquals("Server:乙 已离线", receive(first));
            assertEquals(List.of("丙"), server.users());
        }
    }

    @Test
    void incompleteHandshakeDoesNotBlockAcceptOrShutdown() throws Exception {
        try (var idle = new Socket(HOST, server.port()); var peer = client("甲")) {
            assertEquals(List.of("甲"), server.users());
            server.close();
            assertNull(receive(peer));
        }
    }

    @Test
    void simultaneousSendersPreservePerSenderOrder() throws Exception {
        try (var first = client("甲"); var second = client("乙"); var third = client("丙");
             var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = tasks.submit(() -> sendSequence(first));
            var b = tasks.submit(() -> sendSequence(second));
            int fromFirst = 0;
            int fromSecond = 0;
            for (int i = 0; i < 100; i++) {
                String frame = receive(third);
                if (frame.startsWith("甲:")) {
                    assertEquals("甲:" + fromFirst++, frame);
                } else {
                    assertEquals("乙:" + fromSecond++, frame);
                }
            }
            a.get(5, TimeUnit.SECONDS);
            b.get(5, TimeUnit.SECONDS);
            assertEquals(50, fromFirst);
            assertEquals(50, fromSecond);
        }
    }

    private Void sendSequence(ChatClient client) throws IOException {
        for (int i = 0; i < 50; i++) {
            client.send(Integer.toString(i));
        }
        return null;
    }

    @ParameterizedTest
    @EnumSource(DemoKeys.Mode.class)
    void signedRoundTripWithReloadedKeys(DemoKeys.Mode mode, @TempDir Path folder) throws Exception {
        var senderKeys = DemoKeys.generate(folder, mode);
        assertThrows(IOException.class, () -> DemoKeys.generate(folder, mode));
        var receiverKeys = DemoKeys.load(folder, mode);
        try (var sender = client("甲"); var receiver = client("乙")) {
            String text = "第一行\n第二行: 你好 👋";
            String encrypted = MessageCodec.encrypt(text, senderKeys);
            sender.send(MessageCodec.sign(encrypted, senderKeys));
            String received = receive(receiver);
            assertTrue(received.startsWith("甲:*Encoded_with_" + mode + "*"));
            var decoded = MessageCodec.decode(received.split(":", 2)[1], receiverKeys);
            assertEquals(text, decoded.text());
            assertEquals(PASSED, decoded.digest());
            assertEquals(PASSED, decoded.signature());
            var signedPlain = MessageCodec.sign(MessageCodec.plain(text), senderKeys);
            assertEquals(PASSED, MessageCodec.decode(signedPlain, receiverKeys).signature());
            assertThrows(IllegalArgumentException.class, () -> MessageCodec.encrypt("中".repeat(39), senderKeys));
        }
    }

    @Test
    void plainTextDoesNotTriggerCommandsOrConfuseFrameBoundaries() throws Exception {
        try (var sender = client("甲"); var receiver = client("乙")) {
            for (String text : List.of("/exit", "/showuser", "DSA_sign:", "*Plain*", "a\r\nb", "中文: 消息")) {
                sender.send(MessageCodec.plain(text));
                String body = receive(receiver).split(":", 2)[1];
                assertEquals(text, MessageCodec.decode(body, null).text());
            }
            sender.send("/exit");
            assertEquals("Server:甲 已离线", receive(receiver));
        }
    }
}
