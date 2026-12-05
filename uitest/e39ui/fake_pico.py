"""A fake Pi Pico on the HMI's IBus pty (the local target's), for the Pico config tests (--pico fake).

It reads what the HMI sends to the Pico and answers like the firmware (e39-rpi-fw):

- ConfigStatusRequest: a ConfigStatusResponse with its current config.
- ConfigPush: replaces its whole config with the pushed one (PicoConfigPushObserver,
  configurationManager->saveConfiguration), then reports the new config back.

Everything the HMI sent is recorded, so tests can check what reached the "Pico".
`answer_requests` / `keep_pushed_config` turn the answers off, for a Pico that
doesn't answer or doesn't keep a pushed config.

Packets: source, length (data + 2), destination, data..., XOR of all before
(e39ui/ibus.py). The Pi is 0x81, the Pico 0x31 (IBusDevice.kt).
"""

import os
import select
import threading
import time

from .ibus import packet
from .proto import load_pico

PI, PICO = 0x81, 0x31

ConfigProto_pb2, PiToPico_pb2, PicoToPi_pb2 = load_pico()
ConfigProto = ConfigProto_pb2.ConfigProto
PiToPico = PiToPico_pb2.PiToPico
PicoToPi = PicoToPi_pb2.PicoToPi


def default_config():
    """Like the firmware's DefaultConfigurationProvider: the linsterOS boot splash, the Pi's video."""
    return ConfigProto(
        rpiFwGitCommitHash="fakepico0",
        isIbusLogOutputEnabled=True,
        enabledMaxLogLevelForIbusLog=ConfigProto.INFO,
        enabledMaxLogLevelForPrintfLog=ConfigProto.DEBUG,
        alwaysTurnOnRpiOnStatup=True,
        alwaysTurnOnScreenOnIbusActivity=False,
        scanProgramOnBoot=ConfigProto.LINSTEROS_BOOTSPLASH,
        videoSourceOnBoot=ConfigProto.PI,
        sendBMBTEncodingPacketOnBootup=True,
        videoEncoding=ConfigProto.NTSC,
        aspectRatio=ConfigProto.SixteenNine,
    )


def parse_packets(buf):
    """(packets, rest): whole packets (src, dst, data) at the front of buf, and the bytes after them.

    A byte that can't start a packet with a good checksum is dropped, so the reader
    finds its way back to packet boundaries after noise."""
    packets = []
    while len(buf) >= 2:
        length = buf[1]
        if length < 2:
            buf = buf[1:]
            continue
        total = length + 2
        if len(buf) < total:
            # Either the rest of this packet hasn't arrived, or this byte isn't a packet's
            # start (noise read as a long length). If a whole packet starts further on, skip to it.
            later = next((i for i in range(1, len(buf)) if _frame_at(buf, i)), None)
            if later is None:
                break
            buf = buf[later:]
            continue
        if not _frame_at(buf, 0):
            buf = buf[1:]
            continue
        packets.append((buf[0], buf[2], bytes(buf[3:total - 1])))
        buf = buf[total:]
    return packets, buf


def _frame_at(buf, i):
    """True if a whole packet with a good checksum starts at buf[i]."""
    if len(buf) - i < 2 or buf[i + 1] < 2:
        return False
    total = buf[i + 1] + 2
    if len(buf) - i < total:
        return False
    xor = 0
    for b in buf[i:i + total - 1]:
        xor ^= b
    return xor == buf[i + total - 1]


class FakePico:
    def __init__(self, pty_path, config=None):
        self.pty_path = pty_path
        self._lock = threading.Lock()
        self._config = config or default_config()
        self.answer_requests = True
        self.keep_pushed_config = True
        self.status_requests = 0
        self.pushes = []          # every ConfigProto the HMI pushed, in order
        self.received = []        # every PiToPico message, in order
        self._fd = None
        self._thread = None
        self._stop = threading.Event()

    # --- the test's side ---

    @property
    def config(self):
        with self._lock:
            c = ConfigProto()
            c.CopyFrom(self._config)
            return c

    def reset(self, config=None):
        """A fresh Pico for the next test: the default (or given) config, nothing recorded, answering."""
        with self._lock:
            self._config = config or default_config()
            self.answer_requests = True
            self.keep_pushed_config = True
            self.status_requests = 0
            self.pushes = []
            self.received = []

    def set(self, **fields):
        """Changes fields of the Pico's config, as if set on the Pico itself."""
        with self._lock:
            for k, v in fields.items():
                setattr(self._config, k, v)

    def wait_for_push(self, count=1, timeout_s=10):
        """The `count`th push (1-based), waiting for it."""
        deadline = time.time() + timeout_s
        while time.time() < deadline:
            with self._lock:
                if len(self.pushes) >= count:
                    return self.pushes[count - 1]
            time.sleep(0.05)
        raise AssertionError(f"The HMI didn't push a config to the Pico (pushes: {len(self.pushes)}, "
                             f"wanted {count}) in {timeout_s} s")

    # --- the pty ---

    def start(self):
        self._fd = os.open(self.pty_path, os.O_RDWR | os.O_NOCTTY)
        self._thread = threading.Thread(target=self._run, name="FakePico", daemon=True)
        self._thread.start()

    def stop(self):
        self._stop.set()
        if self._thread:
            self._thread.join(2)
        if self._fd is not None:
            os.close(self._fd)
            self._fd = None

    def _run(self):
        buf = b""
        while not self._stop.is_set():
            ready, _, _ = select.select([self._fd], [], [], 0.2)
            if not ready:
                continue
            try:
                chunk = os.read(self._fd, 4096)
            except OSError:
                return
            if not chunk:
                continue
            packets, buf = parse_packets(buf + chunk)
            for src, dst, data in packets:
                if src == PI and dst == PICO:
                    self._on_message(data)

    def _on_message(self, data):
        try:
            message = PiToPico.FromString(data)
        except Exception:
            return
        with self._lock:
            self.received.append(message)
            if message.messageType == PiToPico.ConfigStatusRequest:
                self.status_requests += 1
                if not self.answer_requests:
                    return
                reply = self._config_response()
            elif message.messageType == PiToPico.ConfigPush:
                pushed = ConfigProto()
                pushed.CopyFrom(message.newConfig)
                self.pushes.append(pushed)
                if self.keep_pushed_config:
                    self._config = pushed
                if not self.answer_requests:
                    return
                # The firmware reports the config back after saving a push.
                reply = self._config_response()
            else:
                return
        self._send(reply)

    def _config_response(self):
        response = PicoToPi(messageType=PicoToPi.ConfigStatusResponse)
        response.configMessage.CopyFrom(self._config)
        return response

    def _send(self, message):
        os.write(self._fd, packet(PICO, PI, message.SerializeToString()))
