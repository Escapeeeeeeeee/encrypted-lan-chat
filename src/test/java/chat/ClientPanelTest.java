package chat;

import chat.net.ChatClient;
import chat.net.ChatServer;
import chat.ui.ClientPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.*;
import java.net.InetAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** 在无显示器环境中操作真实 Swing 控件，两个客户端共用临时演示目录。 */
class ClientPanelTest {
    @Test
    void keyControlsPreviewRestoreAndSignedDelivery(@TempDir Path temp) throws Exception {
        String host = "127.0.0.1";
        try (var server = new ChatServer(InetAddress.getByName(host), 0, (line, count) -> {})) {
            var relay = new FutureTask<Void>(() -> {
                server.serve();
                return null;
            });
            Thread.startVirtualThread(relay);
            try (var first = new ChatClient(host, server.port(), "甲");
                 var second = new ChatClient(host, server.port(), "乙");
                 var a = onEdt(() -> new ClientPanel(first, "甲", host, temp));
                 var b = onEdt(() -> new ClientPanel(second, "乙", host, temp))) {
                click(a, "生成密钥");
                await(() -> button(a, "加密预览").isEnabled());
                click(b, "加载密钥");
                await(() -> button(b, "加密预览").isEnabled());
                JTextArea draft = onEdt(() -> texts(a).filter(JTextArea::isEditable).findFirst().orElseThrow());
                onEdt(() -> {
                    draft.setText("测试消息");
                    return null;
                });
                click(a, "加密预览");
                await(() -> button(a, "还原明文").isEnabled());
                assertFalse(onEdt(draft::isEditable));
                click(a, "还原明文");
                await(draft::isEditable);
                assertEquals("测试消息", onEdt(draft::getText));
                click(a, "加密预览");
                await(() -> button(a, "还原明文").isEnabled());
                click(a, "DSA 签名");
                click(a, "发送密文");
                await(() -> texts(b).anyMatch(area -> area.getText().contains("测试消息")
                        && area.getText().contains("SHA-256  通过") && area.getText().contains("DSA  通过")));
                await(() -> draft.isEditable() && draft.getText().isEmpty());
            }
            server.close();
            relay.get(5, TimeUnit.SECONDS);
        }
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static Stream<Component> components(Component root) {
        if (root instanceof Container container) {
            return Stream.concat(Stream.of(root),
                    Arrays.stream(container.getComponents()).flatMap(ClientPanelTest::components));
        }
        return Stream.of(root);
    }

    private static Stream<JTextArea> texts(ClientPanel panel) {
        return components(panel).filter(JTextArea.class::isInstance).map(JTextArea.class::cast);
    }

    private static AbstractButton button(ClientPanel panel, String label) {
        return components(panel).filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(button -> label.equals(button.getText())).findFirst().orElseThrow();
    }

    private static void click(ClientPanel panel, String label) throws Exception {
        onEdt(() -> {
            AbstractButton target = button(panel, label);
            assertTrue(target.isEnabled(), label);
            target.doClick(0);
            return null;
        });
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!onEdt(condition::getAsBoolean)) {
            assertTrue(System.nanoTime() < deadline, "界面状态更新超时");
            Thread.sleep(20);
        }
    }
}
