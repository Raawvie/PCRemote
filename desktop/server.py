"""Network layer: UDP discovery + TCP control server (newline-delimited JSON)."""
import hashlib
import hmac
import ipaddress
import json
import secrets
import socket
import threading
import time

TCP_PORT = 50505
UDP_PORT = 50506
DISCOVER_MSG = b"PCREMOTE_DISCOVER"
MAX_LINE = 16 * 1024
MAX_FAILS = 5
LOCK_SECONDS = 60


def sign(code: str, nonce: str) -> str:
    return hmac.new(code.encode(), nonce.encode(), hashlib.sha256).hexdigest()


def is_local(ip: str) -> bool:
    try:
        a = ipaddress.ip_address(ip)
    except ValueError:
        return False
    return a.is_private or a.is_loopback or a.is_link_local


class RemoteServer:
    def __init__(self, backend, code, log=lambda event, detail: print(event, detail), mac_lookup=lambda ip: "",
                 tcp_port=TCP_PORT, udp_port=UDP_PORT):
        self.backend = backend
        self.code = code
        self.log = log
        self.mac_lookup = mac_lookup
        self.tcp_port = tcp_port
        self.udp_port = udp_port
        self.running = False
        self._fails = {}          # ip -> (count, locked_until)
        self._clients = set()
        self._lock = threading.Lock()

    # ---------- lifecycle ----------
    def start(self):
        self.tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
            self.tcp.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        else:
            self.tcp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.tcp.bind(("0.0.0.0", self.tcp_port))
        self.tcp.listen(5)
        self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.udp.bind(("0.0.0.0", self.udp_port))
        self.running = True
        threading.Thread(target=self._accept_loop, daemon=True).start()
        threading.Thread(target=self._discovery_loop, daemon=True).start()

    def stop(self):
        self.running = False
        for s in (getattr(self, "tcp", None), getattr(self, "udp", None)):
            if s:
                s.close()
        self.disconnect_all()

    def disconnect_all(self):
        with self._lock:
            clients = list(self._clients)
        for c in clients:
            try:
                c.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass

    # ---------- discovery ----------
    def _discovery_loop(self):
        while self.running:
            try:
                data, addr = self.udp.recvfrom(512)
                if data.strip() == DISCOVER_MSG and is_local(addr[0]):
                    reply = {"app": "pcremote", "name": socket.gethostname(), "port": self.tcp_port}
                    self.udp.sendto(json.dumps(reply).encode(), addr)
            except OSError:
                if not self.running:
                    return
                time.sleep(0.1)   # Windows raises on ICMP port-unreachable

    # ---------- control ----------
    def _accept_loop(self):
        while self.running:
            try:
                conn, addr = self.tcp.accept()
            except OSError:
                if not self.running:
                    return
                time.sleep(0.1)
                continue
            if not is_local(addr[0]):
                conn.close()
                continue
            threading.Thread(target=self._client, args=(conn, addr[0]), daemon=True).start()

    @staticmethod
    def _send(conn, obj):
        conn.sendall((json.dumps(obj) + "\n").encode())

    def _client(self, conn, ip):
        authed = False
        with self._lock:
            self._clients.add(conn)
        try:
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.settimeout(10)
            count, until = self._fails.get(ip, (0, 0))
            if time.time() < until:
                self._send(conn, {"t": "error", "msg": "locked"})
                return
            nonce = secrets.token_hex(16)
            self._send(conn, {"t": "hello", "nonce": nonce})
            reader = conn.makefile("rb")
            msg = json.loads(reader.readline(MAX_LINE) or b"{}")
            expected = sign(self.code, nonce)
            if msg.get("t") != "auth" or not hmac.compare_digest(str(msg.get("mac", "")).encode(), expected.encode()):
                with self._lock:
                    count = self._fails.get(ip, (0, 0))[0] + 1
                    locked = time.time() + LOCK_SECONDS if count >= MAX_FAILS else 0
                    self._fails[ip] = (0 if locked else count, locked)
                self._send(conn, {"t": "error", "msg": "auth"})
                self.log("bad_code", ip)
                return
            authed = True
            self._fails.pop(ip, None)
            local_ip = conn.getsockname()[0]
            self._send(conn, {"t": "ok", "name": socket.gethostname(),
                              "mac": self.mac_lookup(local_ip)})
            self.log("connected", ip)
            conn.settimeout(15)   # the phone pings every 3 seconds
            while self.running:
                line = reader.readline(MAX_LINE)
                if not line.endswith(b"\n"):
                    break
                try:
                    m = json.loads(line)
                    if m.get("t") == "ping":
                        self._send(conn, {"t": "pong"})
                    else:
                        self.dispatch(m)
                except (ValueError, KeyError, TypeError, AttributeError) as e:
                    self.log("bad_command", str(e))
        except (OSError, ValueError, AttributeError):
            pass
        finally:
            with self._lock:
                self._clients.discard(conn)
            conn.close()
            if authed:
                self.backend.release_all()
                self.log("disconnected", ip)

    def dispatch(self, m):
        b, t = self.backend, m["t"]
        clamp = lambda v, lim=3000: max(-lim, min(lim, int(v)))
        if t == "move":
            b.move(clamp(m["x"]), clamp(m["y"]))
        elif t == "scroll":
            b.scroll(clamp(m.get("x", 0)), clamp(m.get("y", 0)))
        elif t == "button":
            if m["b"] in ("left", "right", "middle") and m["a"] in ("click", "down", "up"):
                b.button(m["b"], m["a"])
        elif t == "text":
            b.text(str(m["s"])[:2000])
        elif t == "key":
            mods = [x for x in m.get("mods", []) if x in ("ctrl", "shift", "alt", "win")]
            b.key(str(m["k"]), mods)
        elif t == "media":
            b.media(str(m["k"]))
        elif t == "power":
            self.log("power", str(m["a"]))
            b.power(str(m["a"]))
