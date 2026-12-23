package chat.ui;

import chat.crypto.DemoKeys;
import chat.crypto.DemoKeys.Mode;
import chat.crypto.MessageCodec;
import chat.net.ChatClient;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static javax.swing.SwingUtilities.invokeLater;

public final class ClientPanel extends JPanel implements AutoCloseable {
    private final ChatClient client;
    private final Path keyDir;
    private final JLabel nickname = new JLabel();
    private final JLabel status = new JLabel("已连接");
    private final JLabel keyStatus = new JLabel("未加载密钥");
    private final JTextArea frames = area(18, 33);
    private final JTextArea decoded = area(18, 33);
    private final JTextArea input = area(4, 50);
    private final JComboBox<Mode> mode = new JComboBox<>(Mode.values());
    private final JCheckBox sign = new JCheckBox("DSA 签名");
    private final JButton generate = button("生成密钥", () -> prepareKeys(true));
    private final JButton load = button("加载密钥", () -> prepareKeys(false));
    private final JButton encrypt = button("加密预览", this::encrypt);
    private final JButton restore = button("还原明文", this::restore);
    private final JButton send = button("发送", this::send);
    private final JButton rename = button("改名", this::rename);
    private final JButton list = button("在线用户", this::requestUsers);

    private volatile DemoKeys keys;
    private boolean encrypted;
    private boolean busy;
    private boolean connected = true;

    public ClientPanel(ChatClient client, String name, String endpoint, Path keyDir) {
        super(new BorderLayout(12, 12));
        this.client = client;
        this.keyDir = keyDir;
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        nickname.setText("昵称  " + name);
        add(row(status, new JLabel(endpoint), nickname, rename, list), BorderLayout.NORTH);

        var panes = new JPanel(new GridLayout(1, 2, 12, 0));
        panes.add(pane("收发记录", frames));
        panes.add(pane("消息内容与校验", decoded));
        add(panes, BorderLayout.CENTER);

        var composer = new JPanel(new BorderLayout(6, 6));
        mode.addActionListener(e -> {
            keys = null;
            keyStatus.setText("未加载密钥");
            sign.setSelected(false);
            updateControls();
        });
        composer.add(row(new JLabel("演示模式"), mode, generate, load, keyStatus), BorderLayout.NORTH);
        composer.add(new JScrollPane(input), BorderLayout.CENTER);
        composer.add(row(encrypt, restore, sign, send), BorderLayout.SOUTH);
        add(composer, BorderLayout.SOUTH);
        updateControls();
        Thread.startVirtualThread(this::receive);
    }

    private static JTextArea area(int rows, int columns) {
        var area = new JTextArea(rows, columns);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setMargin(new Insets(8, 8, 8, 8));
        return area;
    }

    private static JPanel pane(String title, JTextArea area) {
        var panel = new JPanel(new BorderLayout(6, 6));
        panel.add(row(new JLabel(title), button("清空", () -> area.setText(""))), BorderLayout.NORTH);
        panel.add(new JScrollPane(area), BorderLayout.CENTER);
        return panel;
    }

    private static JButton button(String label, Runnable action) {
        var button = new JButton(label);
        button.addActionListener(e -> action.run());
        return button;
    }

    private static JPanel row(Component... components) {
        var row = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 2));
        for (Component component : components) {
            row.add(component);
        }
        return row;
    }

    private void updateControls() {
        boolean ready = connected && !busy;
        if (!busy) {
            keyStatus.setText(keys == null ? "未加载密钥" : "已加载 " + keys.mode());
        }
        input.setEditable(ready && !encrypted);
        mode.setEnabled(ready && !encrypted);
        generate.setEnabled(ready && !encrypted);
        load.setEnabled(ready && !encrypted);
        encrypt.setEnabled(ready && keys != null && !encrypted);
        restore.setEnabled(ready && encrypted);
        sign.setEnabled(ready && keys != null);
        send.setEnabled(ready);
        send.setText(encrypted ? "发送密文" : "发送明文");
        rename.setEnabled(ready);
        list.setEnabled(ready);
    }

    // 网络和密钥操作离开 Swing 事件线程，界面状态只在事件线程更新。
    private <T> void runAsync(Callable<T> action, Consumer<T> success) {
        busy = true;
        updateControls();
        Thread.startVirtualThread(() -> {
            try {
                T result = action.call();
                invokeLater(() -> success.accept(result));
            } catch (Exception ex) {
                invokeLater(() -> append(decoded, "操作失败  " + ex.getMessage()));
            } finally {
                invokeLater(() -> {
                    busy = false;
                    updateControls();
                });
            }
        });
    }

    private void prepareKeys(boolean generateNew) {
        Mode selected = (Mode) mode.getSelectedItem();
        keyStatus.setText("处理中…");
        keys = null;
        sign.setSelected(false);
        runAsync(() -> generateNew ? DemoKeys.generate(keyDir, selected) : DemoKeys.load(keyDir, selected),
                result -> keys = result);
    }

    private void encrypt() {
        String text = input.getText();
        if (text.isBlank()) {
            return;
        }
        runAsync(() -> MessageCodec.encrypt(text, keys), body -> {
            input.setText(body);
            encrypted = true;
        });
    }

    private void restore() {
        String body = input.getText();
        runAsync(() -> MessageCodec.decode(body, keys), result -> {
            input.setText(result.text());
            encrypted = false;
        });
    }

    private void send() {
        String text = input.getText();
        if (text.isBlank()) {
            return;
        }
        if (!encrypted && JOptionPane.showConfirmDialog(this, "这条消息将以明文发送，继续吗？",
                "明文提示", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        String body = encrypted ? text : MessageCodec.plain(text);
        boolean signed = sign.isSelected();
        runAsync(() -> {
            String frame = signed ? MessageCodec.sign(body, keys) : body;
            client.send(frame);
            return frame;
        }, frame -> {
            append(frames, "我  " + frame);
            input.setText("");
            encrypted = false;
            sign.setSelected(false);
        });
    }

    private void rename() {
        String next = JOptionPane.showInputDialog(this, "输入新昵称");
        if (next != null && !next.isBlank()) {
            runAsync(() -> {
                client.rename(next.strip());
                return null;
            }, ignored -> {});
        }
    }

    private void requestUsers() {
        runAsync(() -> {
            client.send("/showuser");
            return null;
        }, ignored -> {});
    }

    private void receive() {
        try (client) {
            String line;
            while ((line = client.read()) != null) {
                handle(line);
            }
        } catch (IOException ex) {
            invokeLater(() -> append(decoded, "连接已关闭  " + ex.getMessage()));
        } finally {
            invokeLater(() -> {
                connected = false;
                status.setText("已断开");
                updateControls();
            });
        }
    }

    private void handle(String line) {
        if (line.startsWith(ChatClient.NAME_PREFIX)) {
            invokeLater(() -> nickname.setText("昵称  " + line.substring(ChatClient.NAME_PREFIX.length())));
            return;
        }
        invokeLater(() -> append(frames, line));
        String[] parts = line.split(":", 2);
        if (parts.length < 2 || parts[0].equals("Server")) {
            return;
        }
        try {
            var result = MessageCodec.decode(parts[1], keys);
            String summary = parts[0] + "  " + result.text() + "\n"
                    + "SHA-256  " + label(result.digest()) + "    DSA  " + label(result.signature());
            invokeLater(() -> append(decoded, summary));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            invokeLater(() -> append(decoded, "消息无法解析，请检查演示模式和密钥"));
        }
    }

    private static String label(MessageCodec.Check check) {
        return switch (check) {
            case PASSED -> "通过";
            case FAILED -> "失败";
            case ABSENT -> "无";
            case UNCHECKED -> "未校验";
        };
    }

    private static void append(JTextArea area, String text) {
        area.append(LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + "    " + text + "\n\n");
        area.setCaretPosition(area.getDocument().getLength());
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (IOException ex) {
            System.err.println(ex.getMessage());
        }
    }
}
