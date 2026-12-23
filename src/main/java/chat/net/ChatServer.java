package chat.net;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

import static java.nio.charset.StandardCharsets.UTF_8;

/** TCP 中继。会话表和广播顺序由同一把锁保护，网络写入独立于这把锁。 */
public final class ChatServer implements AutoCloseable {
    private final ServerSocket listener;
    private final Map<String, Session> online = new LinkedHashMap<>();
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    private final BiConsumer<String, Integer> onEvent;

    public ChatServer(InetAddress address, int port, BiConsumer<String, Integer> onEvent) throws IOException {
        this.listener = new ServerSocket(port, 50, address);
        this.onEvent = onEvent;
    }

    public int port() {
        return listener.getLocalPort();
    }

    public synchronized List<String> users() {
        return List.copyOf(online.keySet());
    }

    public void serve() throws IOException {
        try {
            while (!listener.isClosed()) {
                Socket socket = listener.accept();
                connections.add(socket);
                if (listener.isClosed()) {
                    socket.close();
                    connections.remove(socket);
                    break;
                }
                Thread.startVirtualThread(() -> new Session(socket).run());
            }
        } catch (IOException ex) {
            if (!listener.isClosed()) {
                throw ex;
            }
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
        for (Socket socket : connections) {
            socket.close();
        }
    }

    private synchronized boolean register(Session session, String name) {
        if (name == null || name.isBlank() || name.length() > 32 || name.contains(":") || name.startsWith("/")
                || name.chars().anyMatch(Character::isISOControl) || name.equalsIgnoreCase("Server")
                || online.containsKey(name)) {
            return false;
        }
        String oldName = session.name;
        if (oldName != null) {
            online.remove(oldName);
        }
        session.name = name;
        online.put(name, session);
        session.enqueue("Server:/name " + name);
        String notice = oldName == null ? name + " 已上线" : oldName + " 改名为 " + name;
        broadcast(session, "Server:" + notice, notice);
        return true;
    }

    private synchronized void leave(Session session) {
        if (session.name != null && online.remove(session.name, session)) {
            String notice = session.name + " 已离线";
            broadcast(session, "Server:" + notice, notice);
        }
    }

    private synchronized void broadcast(Session sender, String line, String event) {
        for (Session recipient : online.values()) {
            if (recipient != sender) {
                recipient.enqueue(line);
            }
        }
        onEvent.accept(event, online.size());
    }

    private final class Session {
        private final Socket socket;
        private final ArrayBlockingQueue<String> outbound = new ArrayBlockingQueue<>(256);
        private String name;

        Session(Socket socket) {
            this.socket = socket;
        }

        void enqueue(String line) {
            // 慢连接只影响自己的队列。
            if (!outbound.offer(line)) {
                disconnect();
            }
        }

        void run() {
            try (socket) {
                socket.setSoTimeout(15_000);
                var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF_8));
                var out = new PrintWriter(socket.getOutputStream(), true, UTF_8);
                if (!"Connecting...".equals(in.readLine()) || !register(this, in.readLine())) {
                    out.println("Server:昵称已使用或格式无效");
                    return;
                }
                socket.setSoTimeout(0);
                Thread writer = Thread.startVirtualThread(() -> writeLoop(out));
                try {
                    String line;
                    while ((line = in.readLine()) != null && !line.equals("/exit")) {
                        switch (line) {
                            case "/showuser" -> enqueue("Server:在线用户 " + String.join("、", users()));
                            case "/resetname" -> {
                                if (!register(this, in.readLine())) {
                                    enqueue("Server:昵称已使用或格式无效");
                                }
                            }
                            default -> broadcast(this, name + ":" + line, name + " 发送了一条消息");
                        }
                    }
                } finally {
                    writer.interrupt();
                }
            } catch (IOException ex) {
                // 断网、握手超时和服务端关闭都走相同的会话清理路径。
            } finally {
                connections.remove(socket);
                leave(this);
            }
        }

        private void writeLoop(PrintWriter out) {
            try {
                while (!socket.isClosed()) {
                    out.println(outbound.take());
                    if (out.checkError()) {
                        disconnect();
                        return;
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        private void disconnect() {
            try {
                socket.close();
            } catch (IOException ex) {
                System.err.println("关闭连接时出错 " + ex.getMessage());
            }
        }
    }
}
