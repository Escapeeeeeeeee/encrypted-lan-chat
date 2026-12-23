package chat;

import chat.net.ChatClient;
import chat.ui.ClientPanel;
import chat.ui.ServerPanel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;

public final class Main {
    private static final String USAGE = """
            Encrypted LAN Chat - Java 21
            java -jar target/encrypted-lan-chat.jar server [bind-address] [port]
            java -jar target/encrypted-lan-chat.jar client [server-address] [port] [nickname]
            Defaults: 127.0.0.1 9999
            """;

    private Main() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args[0].equals("--help")) {
            System.out.print(USAGE);
            return;
        }
        boolean server = args[0].equals("server");
        if ((!server && !args[0].equals("client")) || args.length > (server ? 3 : 4)) {
            throw new IllegalArgumentException(USAGE);
        }
        String host = args.length > 1 ? args[1] : "127.0.0.1";
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 9999;
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("端口范围为 1–65535");
        }
        try {
            if (server) {
                InetAddress address = InetAddress.getByName(host);
                SwingUtilities.invokeAndWait(() -> ServerPanel.open(address, port));
            } else {
                String name = args.length > 3 ? args[3] : askName();
                if (name == null || name.isBlank()) {
                    return;
                }
                ChatClient client = new ChatClient(host, port, name.strip());
                SwingUtilities.invokeAndWait(() -> openClient(client, name.strip(), host + ":" + port));
            }
        } catch (IOException ex) {
            System.err.println(ex.getMessage());
            JOptionPane.showMessageDialog(null, ex.getMessage(), "连接失败", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String askName() throws Exception {
        var prompt = new FutureTask<>(() -> JOptionPane.showInputDialog(null, "输入昵称（最多 32 个字符）"));
        SwingUtilities.invokeAndWait(prompt);
        return prompt.get();
    }

    private static void openClient(ChatClient client, String name, String endpoint) {
        JFrame frame = new JFrame("Encrypted LAN Chat  ·  客户端");
        var panel = new ClientPanel(client, name, endpoint, Path.of("keys"));
        frame.setContentPane(panel);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (JOptionPane.showConfirmDialog(frame, "退出会话？", "断开连接",
                        JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    panel.close();
                    frame.dispose();
                }
            }
        });
        frame.pack();
        frame.setMinimumSize(new Dimension(810, 500));
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
    }
}
