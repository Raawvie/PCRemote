package ir.pcremote;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** All networking. Plain Java, no Android classes. */
public class RemoteClient {
    public static final int TCP_PORT = 50505;
    public static final int UDP_PORT = 50506;

    public interface Listener {
        void onConnected(String pcName, String mac);
        void onDisconnected(String reason);   // "auth", "locked" or "network"
    }

    private final Listener listener;
    /** Every socket write goes through this single thread. */
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor();
    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile int generation;
    private int moveX, moveY, scrollX, scrollY;
    private boolean flushQueued;

    public RemoteClient(Listener listener) {
        this.listener = listener;
        io.scheduleWithFixedDelay(() -> write("{\"t\":\"ping\"}"), 3, 3, TimeUnit.SECONDS);
    }

    public boolean isConnected() { return out != null; }

    public synchronized void connect(String host, int port, String code) {
        closeSocket();
        final int gen = ++generation;
        new Thread(() -> run(gen, host, port, code), "pcremote-reader").start();
    }

    /** Call once when the client is no longer needed. */
    public void shutdown() {
        disconnect();
        io.shutdown();
    }

    public synchronized void disconnect() {
        generation++;
        closeSocket();
    }

    private synchronized void closeSocket() {
        out = null;
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) { }
            socket = null;
        }
    }

    private void run(int gen, String host, int port, String code) {
        String reason = "network";
        Socket s = new Socket();
        try {
            synchronized (this) {
                if (gen != generation) return;
                socket = s;
            }
            s.connect(new InetSocketAddress(host, port), 4000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(10000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            OutputStream os = s.getOutputStream();
            String hello = in.readLine();
            if (hello == null) throw new IOException("closed");
            if ("locked".equals(field(hello, "msg"))) {
                reason = "locked";
                throw new IOException("locked");
            }
            String auth = "{\"t\":\"auth\",\"mac\":\"" + sign(code, field(hello, "nonce")) + "\"}\n";
            os.write(auth.getBytes(StandardCharsets.UTF_8));
            os.flush();
            String reply = in.readLine();
            if (reply == null) throw new IOException("closed");
            if (!"ok".equals(field(reply, "t"))) {
                reason = "auth";
                throw new IOException("auth");
            }
            synchronized (this) {
                if (gen != generation) return;
                out = os;
            }
            listener.onConnected(field(reply, "name"), field(reply, "mac"));
            while (in.readLine() != null) {
                // only pongs arrive here; a silent PC trips the read timeout
            }
        } catch (Exception ignored) {
            // reported below
        } finally {
            try { s.close(); } catch (IOException ignored) { }
            boolean current;
            synchronized (this) {
                current = gen == generation;
                if (current) {
                    out = null;
                    socket = null;
                }
            }
            if (current) listener.onDisconnected(reason);
        }
    }

    private void write(String line) {
        OutputStream os = out;
        if (os == null) return;
        try {
            os.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
        } catch (IOException e) {
            Socket s = socket;
            if (s != null) try { s.close(); } catch (IOException ignored) { }
        }
    }

    private void send(String json) {
        io.execute(() -> {
            flushPointer();   // keep ordering: pending movement goes before a click
            write(json);
        });
    }

    /** Movement is merged and sent at most every 10 ms so the queue never lags. */
    public synchronized void move(int x, int y) { moveX += x; moveY += y; queueFlush(); }

    public synchronized void scroll(int x, int y) { scrollX += x; scrollY += y; queueFlush(); }

    private void queueFlush() {
        if (flushQueued) return;
        flushQueued = true;
        io.schedule(this::flushPointer, 10, TimeUnit.MILLISECONDS);
    }

    private void flushPointer() {
        int mx, my, sx, sy;
        synchronized (this) {
            mx = moveX; my = moveY; sx = scrollX; sy = scrollY;
            moveX = moveY = scrollX = scrollY = 0;
            flushQueued = false;
        }
        if (mx != 0 || my != 0) write("{\"t\":\"move\",\"x\":" + mx + ",\"y\":" + my + "}");
        if (sx != 0 || sy != 0) write("{\"t\":\"scroll\",\"x\":" + sx + ",\"y\":" + sy + "}");
    }

    public void button(String b, String action) {
        send("{\"t\":\"button\",\"b\":" + quote(b) + ",\"a\":" + quote(action) + "}");
    }

    public void text(String s) { send("{\"t\":\"text\",\"s\":" + quote(s) + "}"); }

    public void key(String k, List<String> mods) {
        StringBuilder m = new StringBuilder("[");
        for (String x : mods) {
            if (m.length() > 1) m.append(',');
            m.append(quote(x));
        }
        send("{\"t\":\"key\",\"k\":" + quote(k) + ",\"mods\":" + m + "]}");
    }

    public void media(String k) { send("{\"t\":\"media\",\"k\":" + quote(k) + "}"); }

    public void power(String a) { send("{\"t\":\"power\",\"a\":" + quote(a) + "}"); }

    // ---------- helpers ----------

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** Reads a simple string field from the server's flat JSON replies. */
    static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    static String sign(String code, String nonce) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(code.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        StringBuilder b = new StringBuilder();
        for (byte x : mac.doFinal(nonce.getBytes(StandardCharsets.UTF_8))) {
            b.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff));
        }
        return b.toString();
    }

    private static Set<InetAddress> broadcastAddresses() throws IOException {
        Set<InetAddress> result = new LinkedHashSet<>();
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!n.isUp() || n.isLoopback()) continue;
            for (InterfaceAddress a : n.getInterfaceAddresses()) {
                if (a.getBroadcast() != null) result.add(a.getBroadcast());
            }
        }
        result.add(InetAddress.getByName("255.255.255.255"));
        return result;
    }

    /** Blocking. Returns ip -> computer name for every PC that answers. */
    public static Map<String, String> discover(int udpPort) throws IOException {
        Map<String, String> found = new LinkedHashMap<>();
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(400);
            byte[] q = "PCREMOTE_DISCOVER".getBytes(StandardCharsets.US_ASCII);
            for (int round = 0; round < 3; round++) {
                for (InetAddress a : broadcastAddresses()) {
                    try { s.send(new DatagramPacket(q, q.length, a, udpPort)); } catch (IOException ignored) { }
                }
                long end = System.currentTimeMillis() + 600;
                while (System.currentTimeMillis() < end) {
                    DatagramPacket p = new DatagramPacket(new byte[1024], 1024);
                    try { s.receive(p); } catch (SocketTimeoutException e) { break; }
                    String r = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    if ("pcremote".equals(field(r, "app"))) {
                        found.put(p.getAddress().getHostAddress(), field(r, "name"));
                    }
                }
            }
        }
        return found;
    }

    public static byte[] magicPacket(String mac) {
        String hex = mac.replaceAll("[:\\-\\s.]", "");
        if (!hex.matches("[0-9a-fA-F]{12}")) throw new IllegalArgumentException("bad MAC");
        byte[] packet = new byte[102];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xff;
        for (int i = 6; i < 102; i++) {
            int j = (i % 6) * 2;
            packet[i] = (byte) Integer.parseInt(hex.substring(j, j + 2), 16);
        }
        return packet;
    }

    /** Blocking. Broadcasts the Wake-on-LAN magic packet several times. */
    public static void wake(String mac, String lastIp) throws IOException, InterruptedException {
        byte[] data = magicPacket(mac);
        List<InetAddress> targets = new ArrayList<>(broadcastAddresses());
        if (lastIp.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) targets.add(InetAddress.getByName(lastIp));
        int sent = 0;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            for (int round = 0; round < 3; round++) {
                for (InetAddress a : targets) {
                    for (int port : new int[] {9, 7}) {
                        try {
                            s.send(new DatagramPacket(data, data.length, a, port));
                            sent++;
                        } catch (IOException ignored) { }
                    }
                }
                Thread.sleep(100);
            }
        }
        if (sent == 0) throw new IOException("nothing sent");
    }
}
