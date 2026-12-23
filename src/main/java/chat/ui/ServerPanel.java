package chat.ui;

import chat.net.ChatServer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

public final class ServerPanel extends JPanel {
    private final JTextArea events = new JTextArea(19, 56);
    private final JLabel status = new JLabel();
    private final ChatServer server;

    public static void open(InetAddress address, int port) {
        try {
            var panel = new ServerPanel(address, port);
            JFrame frame = new JFrame("Encrypted LAN Chat  ·  服务端");
            frame.setContentPane(panel);
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent event) {
                    panel.stop();
                }
            });
            frame.pack();
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
            Thread.startVirtualThread(panel::serve);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(null, ex.getMessage(), "监听失败", JOptionPane.ERROR_MESSAGE);
        }
    }

    private ServerPanel(InetAddress address, int port) throws IOException {
        super(new BorderLayout(12, 12));
        String endpoint = address.getHostAddress() + ":" + port;
        server = new ChatServer(address, port, (event, count) -> SwingUtilities.invokeLater(() -> {
            status.setText(endpoint + "    在线 " + count);
            append(event);
        }));
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        events.setEditable(false);
        events.setLineWrap(true);
        status.setText(endpoint + "    在线 0");
        add(status, BorderLayout.NORTH);
        add(new JScrollPane(events), BorderLayout.CENTER);
        JButton users = new JButton("在线用户");
        users.addActionListener(e -> append("在线用户  " + String.join("、", server.users())));
        JButton clear = new JButton("清空");
        clear.addActionListener(e -> events.setText(""));
        JButton save = new JButton("导出事件日志");
        save.addActionListener(e -> save());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING));
        actions.add(users);
        actions.add(clear);
        actions.add(save);
        add(actions, BorderLayout.SOUTH);
        append("服务已启动");
    }

    private void serve() {
        try {
            server.serve();
        } catch (IOException ex) {
            stop();
            SwingUtilities.invokeLater(() -> append("监听已停止  " + ex.getMessage()));
        }
    }

    private void stop() {
        try {
            server.close();
        } catch (IOException ex) {
            System.err.println(ex.getMessage());
        }
    }

    private void append(String text) {
        events.append(LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + "    " + text + "\n");
        events.setCaretPosition(events.getDocument().getLength());
    }

    private void save() {
        try {
            Path folder = Files.createDirectories(Path.of("logs"));
            Path file = Files.createTempFile(folder, "events-", ".log");
            Files.writeString(file, events.getText());
            append("已保存至 " + file);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "导出失败", JOptionPane.ERROR_MESSAGE);
        }
    }
}
