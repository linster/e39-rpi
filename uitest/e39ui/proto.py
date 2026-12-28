"""The probe's Python gRPC code, generated from the HMI's probe.proto on first use.

Nothing generated is committed: the stubs are built into uitest/.gen/ with
grpcio-tools whenever probe.proto is newer than them.
"""

import importlib
import os
import sys

UITEST = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = os.path.dirname(UITEST)
PROTO_ROOT = os.path.join(REPO, "composeApp", "src", "desktopMain", "proto")
PROTO = os.path.join(PROTO_ROOT, "e39hmi_test", "v1", "probe.proto")
GEN = os.path.join(UITEST, ".gen")


def _generate():
    from grpc_tools import protoc
    import grpc_tools

    os.makedirs(GEN, exist_ok=True)
    well_known = os.path.join(os.path.dirname(grpc_tools.__file__), "_proto")
    args = ["protoc", f"-I{PROTO_ROOT}", f"-I{well_known}",
            f"--python_out={GEN}", f"--grpc_python_out={GEN}", PROTO]
    if protoc.main(args) != 0:
        raise RuntimeError(f"protoc failed for {PROTO}")
    # Packages for e39hmi_test/v1 so "import e39hmi_test.v1.probe_pb2" works.
    for d in (os.path.join(GEN, "e39hmi_test"), os.path.join(GEN, "e39hmi_test", "v1")):
        open(os.path.join(d, "__init__.py"), "a").close()


def load():
    """(probe_pb2, probe_pb2_grpc), generating them if needed."""
    out = os.path.join(GEN, "e39hmi_test", "v1", "probe_pb2.py")
    if not os.path.exists(out) or os.path.getmtime(out) < os.path.getmtime(PROTO):
        _generate()
    if GEN not in sys.path:
        sys.path.insert(0, GEN)
    pb2 = importlib.import_module("e39hmi_test.v1.probe_pb2")
    grpc_pb2 = importlib.import_module("e39hmi_test.v1.probe_pb2_grpc")
    return pb2, grpc_pb2


PICO_PROTO_ROOT = os.path.join(PROTO_ROOT, "pico")
PICO_PROTOS = ["ConfigProto.proto", "PiToPico.proto", "PicoToPi.proto"]
PICO_GEN = os.path.join(GEN, "pico")


def load_pico():
    """(ConfigProto_pb2, PiToPico_pb2, PicoToPi_pb2): the Pi<->Pico messages, generated like the probe's.

    The pico protos import each other by bare file name ("ConfigProto.proto"), so they're
    generated flat into .gen/pico/, which goes on sys.path."""
    newest_source = max(os.path.getmtime(os.path.join(PICO_PROTO_ROOT, p)) for p in PICO_PROTOS)
    outs = [os.path.join(PICO_GEN, p.replace(".proto", "_pb2.py")) for p in PICO_PROTOS]
    if any(not os.path.exists(o) or os.path.getmtime(o) < newest_source for o in outs):
        from grpc_tools import protoc
        os.makedirs(PICO_GEN, exist_ok=True)
        args = ["protoc", f"-I{PICO_PROTO_ROOT}", f"--python_out={PICO_GEN}"] + \
               [os.path.join(PICO_PROTO_ROOT, p) for p in PICO_PROTOS]
        if protoc.main(args) != 0:
            raise RuntimeError(f"protoc failed for {PICO_PROTOS} in {PICO_PROTO_ROOT}")
    if PICO_GEN not in sys.path:
        sys.path.insert(0, PICO_GEN)
    return tuple(importlib.import_module(p.replace(".proto", "_pb2")) for p in PICO_PROTOS)


PIM_PROTOS = [
    os.path.join("e39pim_api", "v1", "common.proto"),
    os.path.join("e39pim_api", "v1", "status.proto"),
    os.path.join("e39pim_api", "v1", "calendar.proto"),
]


def load_pim_calendar():
    """(common_pb2, status_pb2, status_pb2_grpc, calendar_pb2, calendar_pb2_grpc)."""
    sources = [os.path.join(PROTO_ROOT, p) for p in PIM_PROTOS]
    newest_source = max(os.path.getmtime(s) for s in sources)
    out_cal = os.path.join(GEN, "e39pim_api", "v1", "calendar_pb2_grpc.py")
    if not os.path.exists(out_cal) or os.path.getmtime(out_cal) < newest_source:
        from grpc_tools import protoc
        import grpc_tools

        os.makedirs(GEN, exist_ok=True)
        well_known = os.path.join(os.path.dirname(grpc_tools.__file__), "_proto")
        args = ["protoc", f"-I{PROTO_ROOT}", f"-I{well_known}",
                f"--python_out={GEN}", f"--grpc_python_out={GEN}"] + sources
        if protoc.main(args) != 0:
            raise RuntimeError(f"protoc failed for {PIM_PROTOS}")
        for d in (os.path.join(GEN, "e39pim_api"), os.path.join(GEN, "e39pim_api", "v1")):
            open(os.path.join(d, "__init__.py"), "a").close()
    if GEN not in sys.path:
        sys.path.insert(0, GEN)
    return (
        importlib.import_module("e39pim_api.v1.common_pb2"),
        importlib.import_module("e39pim_api.v1.status_pb2"),
        importlib.import_module("e39pim_api.v1.status_pb2_grpc"),
        importlib.import_module("e39pim_api.v1.calendar_pb2"),
        importlib.import_module("e39pim_api.v1.calendar_pb2_grpc"),
    )
