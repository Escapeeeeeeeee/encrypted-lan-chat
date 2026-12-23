package chat.net;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 每条命令或消息占一行，消息体的编码由客户端负责。 */
public final class ChatClient implements AutoCloseable {
    public static final String NAME_PREFIX = "Server:/name ";
    private final Socket socket = new Socket();
    private final BufferedReader reader;
    private final BufferedWriter writer;

    public ChatClient(String host, int port, String name) throws IOException {
        try {
            socket.connect(new InetSocketAddress(host, port), 5_000);
            socket.setSoTimeout(15_000);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), UTF_8));
            send("Connecting...");
            send(name);
            String response = read();
            if (!(NAME_PREFIX + name).equals(response)) {
                throw new IOException(response == null ? "服务器未确认连接" : response);
            }
            socket.setSoTimeout(0);
        } catch (IOException | RuntimeException ex) {
            socket.close();
            throw ex;
        }
    }

    public synchronized void send(String line) throws IOException {
        checkLine(line);
        writer.write(line);
        writer.newLine();
        writer.flush();
    }

    public synchronized void rename(String name) throws IOException {
        checkLine(name);
        send("/resetname");
        send(name);
    }

    private static void checkLine(String line) {
        if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("协议帧必须为单行");
        }
    }

    public String read() throws IOException {
        return reader.readLine();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
