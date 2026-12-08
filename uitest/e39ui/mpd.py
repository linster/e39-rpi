"""Lightweight MPD protocol test helper for uitest live-MPD integration tests."""

import socket


def _quote(arg):
    s = str(arg)
    if not s or any(c in s for c in (' ', '"', '\\', '\t', "'")):
        escaped = s.replace("\\", "\\\\").replace('"', '\\"')
        return f'"{escaped}"'
    return s


class MpdTestError(RuntimeError):
    pass


class MpdTestClient:
    """Minimal synchronous TCP client for inspecting and controlling a live MPD daemon."""

    def __init__(self, host="localhost", port=6600, timeout_s=5.0):
        self.host = host
        self.port = int(port)
        self.timeout_s = timeout_s
        self._sock = None
        self._reader = None
        self.server_version = None

    def connect(self):
        self._sock = socket.create_connection((self.host, self.port), timeout=self.timeout_s)
        self._sock.settimeout(self.timeout_s)
        self._reader = self._sock.makefile("r", encoding="utf-8", newline="\n")
        greeting = self._reader.readline()
        if not greeting.startswith("OK MPD "):
            raise MpdTestError(f"Unexpected MPD greeting from {self.host}:{self.port}: {greeting!r}")
        self.server_version = greeting[len("OK MPD "):].strip()
        return self

    def close(self):
        if self._reader is not None:
            try:
                self._reader.close()
            except OSError:
                pass
            self._reader = None
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None

    def __enter__(self):
        return self.connect()

    def __exit__(self, *_):
        self.close()

    def command(self, name, *args):
        """Send one MPD command and return list of (key, value) response pairs."""
        line = " ".join([name] + [_quote(a) for a in args]) + "\n"
        self._sock.sendall(line.encode("utf-8"))
        pairs = []
        while True:
            resp = self._reader.readline()
            if not resp:
                raise MpdTestError("MPD closed connection unexpectedly")
            resp = resp.rstrip("\r\n")
            if resp == "OK":
                return pairs
            if resp.startswith("ACK "):
                raise MpdTestError(f"MPD error for {name!r}: {resp}")
            if ": " in resp:
                k, v = resp.split(": ", 1)
                pairs.append((k, v))

    def status(self):
        return dict(self.command("status"))

    def currentsong(self):
        return dict(self.command("currentsong"))

    def queue_files(self):
        return [v for k, v in self.command("playlistinfo") if k == "file"]

    def list_all_files(self, path=""):
        args = [path] if path else []
        return [v for k, v in self.command("listall", *args) if k == "file"]

    def save_state(self):
        """Snapshot queue, playback state, and modes so a test can restore them afterwards."""
        st = self.status()
        return {
            "files": self.queue_files(),
            "state": st.get("state", "stop"),
            "song": int(st["song"]) if "song" in st else None,
            "elapsed": float(st["elapsed"]) if "elapsed" in st else 0.0,
            "repeat": st.get("repeat", "0"),
            "random": st.get("random", "0"),
            "single": st.get("single", "0"),
            "consume": st.get("consume", "0"),
        }

    def restore_state(self, snap):
        self.command("clear")
        for f in snap["files"]:
            self.command("add", f)
        self.command("repeat", snap["repeat"])
        self.command("random", snap["random"])
        self.command("single", snap["single"])
        self.command("consume", snap["consume"])
        if snap["state"] in ("play", "pause") and snap["song"] is not None and snap["files"]:
            self.command("play", snap["song"])
            if snap["elapsed"] > 0:
                try:
                    self.command("seekcur", f"{snap['elapsed']:.1f}")
                except MpdTestError:
                    pass
            if snap["state"] == "pause":
                self.command("pause", 1)
        else:
            self.command("stop")
