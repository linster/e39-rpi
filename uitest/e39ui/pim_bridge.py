"""The PIM bridge's calendar API (e39pim_api/v1/calendar.proto), for tests that set up their
own events: the HMI's calendar shows the bridge's.

The Python gRPC code is generated into uitest/.gen/ on first use, like the probe's (proto.py).
Times are in this machine's zone, the one the local HMI shows them in.
"""

import datetime
import importlib
import os
import sys
from zoneinfo import ZoneInfo

import grpc

from e39ui.proto import GEN, PROTO_ROOT

PIM_PROTOS = ["e39pim_api/v1/common.proto", "e39pim_api/v1/calendar.proto"]


def load_pim():
    """(calendar_pb2, calendar_pb2_grpc), generating them if needed."""
    srcs = [os.path.join(PROTO_ROOT, p) for p in PIM_PROTOS]
    outs = [os.path.join(GEN, p.replace(".proto", "_pb2.py")) for p in PIM_PROTOS]
    if any(not os.path.exists(o) or os.path.getmtime(o) < os.path.getmtime(s) for s, o in zip(srcs, outs)):
        from grpc_tools import protoc
        import grpc_tools

        os.makedirs(GEN, exist_ok=True)
        well_known = os.path.join(os.path.dirname(grpc_tools.__file__), "_proto")
        args = ["protoc", f"-I{PROTO_ROOT}", f"-I{well_known}",
                f"--python_out={GEN}", f"--grpc_python_out={GEN}"] + srcs
        if protoc.main(args) != 0:
            raise RuntimeError(f"protoc failed for {PIM_PROTOS}")
        for d in (os.path.join(GEN, "e39pim_api"), os.path.join(GEN, "e39pim_api", "v1")):
            open(os.path.join(d, "__init__.py"), "a").close()
    if GEN not in sys.path:
        sys.path.insert(0, GEN)
    return (importlib.import_module("e39pim_api.v1.calendar_pb2"),
            importlib.import_module("e39pim_api.v1.calendar_pb2_grpc"))


def local_zone():
    """(ZoneInfo, IANA name) of this machine's zone ($TZ, /etc/localtime, or /etc/timezone)."""
    tz = os.environ.get("TZ", "").lstrip(":")
    if tz:
        return ZoneInfo(tz), tz
    path = os.path.realpath("/etc/localtime")
    if "zoneinfo/" in path:
        name = path.split("zoneinfo/", 1)[1]
        return ZoneInfo(name), name
    if os.path.exists("/etc/timezone"):
        with open("/etc/timezone") as f:
            name = f.read().strip()
        if name:
            return ZoneInfo(name), name
    raise RuntimeError("Can't determine local IANA time zone (set TZ or link /etc/localtime into zoneinfo/)")


def _utc(dt):
    """A zone-aware datetime as naive UTC, as Timestamp.FromDatetime wants it."""
    return dt.astimezone(datetime.timezone.utc).replace(tzinfo=None)


class CalendarBridge:
    """Makes events in a writable calendar of the bridge, and deletes them again (delete_created)."""

    def __init__(self, address, calendar_name="Test calendar"):
        self.pb2, grpc_pb2 = load_pim()
        self.channel = grpc.insecure_channel(address)
        self.stub = grpc_pb2.CalendarServiceStub(self.channel)
        self.zone, self.zone_name = local_zone()
        self.calendar_name = calendar_name
        self.created = []

    def calendar(self):
        """The writable calendar events are made in (`calendar_name`)."""
        calendars = self.stub.ListCalendars(self.pb2.ListCalendarsRequest(), timeout=10).calendars
        for c in calendars:
            if c.name == self.calendar_name and c.has_events and not c.read_only:
                return c
        raise LookupError(f"No writable calendar {self.calendar_name!r} in the bridge; it has "
                          f"{[c.name for c in calendars]} (e39-rpi-pim scripts/run-dev.sh --test-calendar)")

    def at(self, day, hour, minute=0):
        """`day` (a date) at hour:minute in this machine's zone."""
        return datetime.datetime.combine(day, datetime.time(hour, minute), tzinfo=self.zone)

    def _create(self, event):
        created = self.stub.CreateEvent(
            self.pb2.CreateEventRequest(calendar_id=self.calendar().id, event=event), timeout=10)
        self.created.append(created)
        return created

    def create_timed(self, summary, start, end):
        """A timed event from `start` to `end` (zone-aware datetimes)."""
        event = self.pb2.Event(summary=summary, time_zone=self.zone_name)
        event.start.FromDatetime(_utc(start))
        event.end.FromDatetime(_utc(end))
        return self._create(event)

    def create_all_day(self, summary, day, days=1):
        """An all-day event starting on `day` (a date) and lasting `days` day(s)."""
        end = day + datetime.timedelta(days=days)
        event = self.pb2.Event(summary=summary, all_day=True)
        event.start_date.year, event.start_date.month, event.start_date.day = day.year, day.month, day.day
        event.end_date.year, event.end_date.month, event.end_date.day = end.year, end.month, end.day
        return self._create(event)

    def occurrences(self, start, end):
        """The occurrences from `start` to `end` (zone-aware datetimes), in every calendar."""
        request = self.pb2.ListEventsRequest(time_zone=self.zone_name)
        request.start.FromDatetime(_utc(start))
        request.end.FromDatetime(_utc(end))
        return list(self.stub.ListEvents(request, timeout=10).occurrences)

    def spans_days(self, occurrence):
        """Whether an occurrence's start and end fall on different local dates (which triggers #12
        in the week view, including timed events ending at 00:00 the next day)."""
        if occurrence.all_day:
            start = datetime.date(occurrence.start_date.year, occurrence.start_date.month, occurrence.start_date.day)
            end = datetime.date(occurrence.end_date.year, occurrence.end_date.month, occurrence.end_date.day)
            return (end - start).days > 1
        start = occurrence.start.ToDatetime(tzinfo=datetime.timezone.utc).astimezone(self.zone)
        end = occurrence.end.ToDatetime(tzinfo=datetime.timezone.utc).astimezone(self.zone)
        return end.date() > start.date()

    def delete_created(self):
        """Deletes the events this made, newest first; already gone is fine."""
        errors = []
        while self.created:
            event = self.created.pop()
            try:
                self.stub.DeleteEvent(
                    self.pb2.DeleteEventRequest(event_id=event.event_id, revision=event.revision), timeout=10)
            except grpc.RpcError as e:
                if e.code() == grpc.StatusCode.ABORTED:
                    # Changed since (e.g. a sync): delete the current revision.
                    try:
                        current = self.stub.GetEvent(self.pb2.GetEventRequest(event_id=event.event_id), timeout=10)
                        self.stub.DeleteEvent(
                            self.pb2.DeleteEventRequest(event_id=event.event_id, revision=current.revision), timeout=10)
                    except grpc.RpcError as e2:
                        if e2.code() != grpc.StatusCode.NOT_FOUND:
                            errors.append(e2)
                elif e.code() != grpc.StatusCode.NOT_FOUND:
                    errors.append(e)
        if errors:
            raise errors[0]

    def close(self):
        self.channel.close()
