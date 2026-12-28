"""Self-contained live HMI test for Calendar event attachments (#243) over real gRPC.

Spins up an in-process Python gRPC server implementing `e39pim.v1.CalendarService` and
`StatusService`, launches a `LocalTarget` HMI pointed at it, and exercises:
1. Capability gating: `"Attach to Calendar Event..."` is hidden when only Google Calendar
   (`supports_attachments = false`) is present, and appears as soon as a writable CalDAV
   calendar (`supports_attachments = true`) is reported.
2. Attaching a file from File Manager to an existing upcoming event via `ActionRouter`
   (`CalendarAttachFileActionHandler` -> `UpdateEvent` with `add_attachments`).
3. Opening the event in `CalendarEventEditScreen` -> `📎 Files (2)` -> viewing both photos
   in `PhotoCollectionGridScreen` (`View Pictures (2)...`) and opening one via `ActionRouter`
   in `ImageViewerScreen`.
"""

from concurrent import futures
import datetime
import os
import queue
import struct
import threading
import time
import zlib

import grpc
from google.protobuf.timestamp_pb2 import Timestamp

from e39ui import proto
from e39ui.hmi import Hmi
from e39ui.targets.local import LocalTarget, free_port


def _make_png_bytes(rgb: tuple[int, int, int], width: int = 320, height: int = 200) -> bytes:
    r, g, b = rgb
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        border_y = y < 12 or y >= height - 12
        band = (height // 2 - 20) <= y <= (height // 2 + 20)
        for x in range(width):
            border_x = x < 12 or x >= width - 12
            if border_x or border_y:
                raw.extend((235, 240, 245))
            elif band and (width // 5 <= x <= width - width // 5):
                raw.extend((min(255, r + 60), min(255, g + 60), min(255, b + 60)))
            else:
                raw.extend((r, g, b))

    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), level=6))
        + chunk(b"IEND", b"")
    )


def _ts(dt: datetime.datetime) -> Timestamp:
    t = Timestamp()
    t.FromDatetime(dt.astimezone(datetime.timezone.utc))
    return t


class _FakeCalendarBridge:
    def __init__(self):
        (
            self.common_pb2,
            self.status_pb2,
            self.status_grpc,
            self.cal_pb2,
            self.cal_grpc,
        ) = proto.load_pim_calendar()
        self.lock = threading.Lock()
        self.watchers: list[queue.Queue] = []

        # Start with ONLY a Google Calendar (supports_attachments=False)
        self.calendars = [
            self.cal_pb2.Calendar(
                id="google-1",
                name="Google Primary",
                account_id="acc-g",
                account_name="Google",
                color_argb=0xFFDB4437,
                read_only=False,
                has_events=True,
                has_todos=False,
                supports_attachments=False,
            ),
        ]

        local_tz = datetime.datetime.now().astimezone().tzinfo
        tomorrow = (datetime.datetime.now(local_tz) + datetime.timedelta(days=1)).date()
        start = datetime.datetime(tomorrow.year, tomorrow.month, tomorrow.day, 2, 0, tzinfo=local_tz)
        end = datetime.datetime(tomorrow.year, tomorrow.month, tomorrow.day, 4, 0, tzinfo=local_tz)
        self.events = {
            "ev-meet": {
                "calendar_id": "caldav-1",
                "summary": "Spring Car Meet",
                "location": "Wascana Centre",
                "description": "Bring cameras",
                "start": start,
                "end": end,
                "color_argb": 0xFF1F6FEB,
                "revision": 1,
                "attachments": [
                    {
                        "filename": "venue-map.png",
                        "mime_type": "image/png",
                        "bytes": _make_png_bytes((24, 112, 72)),
                        "is_inline": True,
                        "uri": "",
                    }
                ],
            }
        }
        self.update_calls = []

        self.port = free_port()
        self.server = grpc.server(futures.ThreadPoolExecutor(max_workers=8))
        self.status_grpc.add_StatusServiceServicer_to_server(self._status_servicer(), self.server)
        self.cal_grpc.add_CalendarServiceServicer_to_server(self._cal_servicer(), self.server)
        self.server.add_insecure_port(f"127.0.0.1:{self.port}")
        self.server.start()

    @property
    def address(self) -> str:
        return f"127.0.0.1:{self.port}"

    def enable_caldav_calendar(self):
        with self.lock:
            self.calendars.append(
                self.cal_pb2.Calendar(
                    id="caldav-1",
                    name="Car Club",
                    account_id="acc-dav",
                    account_name="Nextcloud",
                    color_argb=0xFF1F6FEB,
                    read_only=False,
                    has_events=True,
                    has_todos=False,
                    supports_attachments=True,
                )
            )
            notice = self.cal_pb2.ChangeNotice(
                calendars_changed=self.cal_pb2.ChangeNotice.CalendarsChanged()
            )
            for q in self.watchers:
                q.put(notice)

    def stop(self):
        with self.lock:
            for q in self.watchers:
                q.put(None)
        self.server.stop(grace=1)

    def _to_event_proto(self, eid: str, ev: dict):
        atts = [
            self.cal_pb2.EventAttachment(
                index=idx,
                filename=a["filename"],
                mime_type=a["mime_type"],
                size_bytes=len(a["bytes"]) if a["is_inline"] else 0,
                is_inline=a["is_inline"],
                uri=a["uri"],
            )
            for idx, a in enumerate(ev["attachments"])
        ]
        return self.cal_pb2.Event(
            event_id=eid,
            calendar_id=ev["calendar_id"],
            summary=ev["summary"],
            location=ev["location"],
            description=ev["description"],
            all_day=False,
            start=_ts(ev["start"]),
            end=_ts(ev["end"]),
            time_zone="UTC",
            color_argb=ev["color_argb"],
            read_only=False,
            revision=ev["revision"],
            attachments=atts,
        )

    def _status_servicer(self):
        outer = self

        class _Svc(outer.status_grpc.StatusServiceServicer):
            def GetStatus(self, request, context):
                return outer.status_pb2.BridgeStatus(
                    akonadi_state=outer.status_pb2.AKONADI_STATE_RUNNING,
                    bridge_version="uitest-fake",
                    akonadi_version="25.08",
                )

        return _Svc()

    def _cal_servicer(self):
        outer = self

        class _Svc(outer.cal_grpc.CalendarServiceServicer):
            def ListCalendars(self, request, context):
                with outer.lock:
                    return outer.cal_pb2.ListCalendarsResponse(calendars=list(outer.calendars))

            def ListEvents(self, request, context):
                with outer.lock:
                    allowed = set(request.calendar_ids)
                    active_ids = {c.id for c in outer.calendars}
                    occs = []
                    for eid, ev in outer.events.items():
                        if ev["calendar_id"] not in active_ids:
                            continue
                        if allowed and ev["calendar_id"] not in allowed:
                            continue
                        occs.append(
                            outer.cal_pb2.EventOccurrence(
                                event_id=eid,
                                calendar_id=ev["calendar_id"],
                                summary=ev["summary"],
                                location=ev["location"],
                                all_day=False,
                                start=_ts(ev["start"]),
                                end=_ts(ev["end"]),
                                color_argb=ev["color_argb"],
                                recurring=False,
                                read_only=False,
                                revision=ev["revision"],
                                has_attachments=bool(ev["attachments"]),
                            )
                        )
                    return outer.cal_pb2.ListEventsResponse(occurrences=occs)

            def GetEvent(self, request, context):
                with outer.lock:
                    ev = outer.events.get(request.event_id)
                    if ev is None:
                        context.abort(grpc.StatusCode.NOT_FOUND, "unknown event")
                    return outer._to_event_proto(request.event_id, ev)

            def GetEventAttachment(self, request, context):
                with outer.lock:
                    ev = outer.events.get(request.event_id)
                    if ev is None or request.index < 0 or request.index >= len(ev["attachments"]):
                        context.abort(grpc.StatusCode.NOT_FOUND, "unknown attachment")
                    att = ev["attachments"][request.index]
                    if not att["is_inline"]:
                        context.abort(grpc.StatusCode.FAILED_PRECONDITION, "URI attachment")
                    return outer.common_pb2.AttachmentData(
                        filename=att["filename"],
                        mime_type=att["mime_type"],
                        data=att["bytes"],
                    )

            def UpdateEvent(self, request, context):
                with outer.lock:
                    eid = request.event.event_id
                    ev = outer.events.get(eid)
                    if ev is None:
                        context.abort(grpc.StatusCode.NOT_FOUND, "unknown event")
                    for idx in sorted(set(request.remove_attachment_indices), reverse=True):
                        if 0 <= idx < len(ev["attachments"]):
                            ev["attachments"].pop(idx)
                    for added in request.add_attachments:
                        ev["attachments"].append(
                            {
                                "filename": added.filename,
                                "mime_type": added.mime_type,
                                "bytes": bytes(added.data),
                                "is_inline": True,
                                "uri": "",
                            }
                        )
                    ev["revision"] += 1
                    outer.update_calls.append(
                        (eid, [a.filename for a in request.add_attachments], list(request.remove_attachment_indices))
                    )
                    notice = outer.cal_pb2.ChangeNotice(
                        events_changed=outer.cal_pb2.ChangeNotice.EventsChanged()
                    )
                    for q in outer.watchers:
                        q.put(notice)
                    return outer._to_event_proto(eid, ev)

            def WatchChanges(self, request, context):
                q: queue.Queue = queue.Queue()
                with outer.lock:
                    outer.watchers.append(q)
                yield outer.cal_pb2.ChangeNotice(ready=outer.cal_pb2.ChangeNotice.Ready())
                try:
                    while context.is_active():
                        try:
                            item = q.get(timeout=0.5)
                        except queue.Empty:
                            continue
                        if item is None:
                            return
                        yield item
                finally:
                    with outer.lock:
                        if q in outer.watchers:
                            outer.watchers.remove(q)

        return _Svc()


def test_calendar_attachments_gating_attach_and_view(out_dir, pytestconfig):
    bridge = _FakeCalendarBridge()
    run_out = os.path.join(out_dir, "calendar_attachments_243")
    os.makedirs(run_out, exist_ok=True)
    target = LocalTarget(
        run_out,
        jar=pytestconfig.getoption("--jar"),
        bridge=bridge.address,
        show=pytestconfig.getoption("--show"),
        capture=pytestconfig.getoption("--probe-capture"),
    )
    try:
        target.start()
        hmi = Hmi(target.address)
        hmi.out_dir = run_out
        target.wait_ready(hmi)
        if hmi.state().screen.startswith("Oobe"):
            hmi.go("BMWMainMenu")
            hmi.wait_idle(from_now=True)

        # Put sample files in File Manager's isolated browse dir
        flyer_path = os.path.join(target.files_dir, "meet-flyer.png")
        with open(flyer_path, "wb") as f:
            f.write(_make_png_bytes((28, 76, 138)))
        schedule_path = os.path.join(target.files_dir, "schedule.txt")
        with open(schedule_path, "w") as f:
            f.write("10:00 Arrival\n11:00 Group photo\n")

        # 1. With ONLY Google Calendar (supports_attachments=False):
        #    Open WeekScreen so status/calendars warm the cache, then check File Manager sidebar.
        hmi.go("WeekScreen")
        time.sleep(1.0)
        hmi.go("FileManagerScreen")
        hmi.wait_for(lambda _: any("meet-flyer.png" in t.text for t in hmi.items()), "meet-flyer.png visible")
        hmi.wait_idle(from_now=True)
        if not any(t.selected for t in hmi.items()):
            hmi.right(1)
            hmi.wait_idle(from_now=True)
        hmi.select(r"meet-flyer\.png")
        hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar (Google Calendar only)")
        hmi.wait_idle(from_now=True)
        hmi.expect_text(r"Attach to Calendar Event", present=False)
        hmi.select(r"^Go Back$")
        hmi.wait_for(lambda s: not s.side_pane_open, "FileSidebar closed")

        # 2. Enable writable CalDAV calendar (supports_attachments=True) -> WatchChanges refreshes cache!
        bridge.enable_caldav_calendar()
        time.sleep(1.2)
        hmi.select(r"meet-flyer\.png")
        hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar (CalDAV enabled)")
        hmi.wait_idle(from_now=True)
        hmi.expect_text(r"^Attach to Calendar Event\.\.\.$")
        hmi.shot("cal-01-filemanager-attach-action")

        # 3. Attach to Existing Event -> Spring Car Meet
        hmi.select(r"^Attach to Calendar Event\.\.\.$")
        hmi.wait_for(lambda _: any("Create New Event" in t.text for t in hmi.items()), "Attach to Calendar prompt")
        hmi.wait_idle(from_now=True)
        hmi.shot("cal-02-attach-choice-pane")

        hmi.select(r"^Attach to Existing Event\.\.\.$")
        hmi.wait_for(lambda _: any("Spring Car Meet" in t.text for t in hmi.items()), "Upcoming event picker")
        hmi.wait_idle(from_now=True)
        hmi.shot("cal-03-choose-existing-event")

        hmi.select(r"Spring Car Meet")
        hmi.wait_for(lambda _: len(bridge.update_calls) == 1, "UpdateEvent RPC received")
        assert bridge.update_calls[0][1] == ["meet-flyer.png"], bridge.update_calls
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)

        # 4. Open Spring Car Meet in WeekScreen -> CalendarEventEditScreen -> 📎 Files (2)
        hmi.go("WeekScreen")
        hmi.wait_for(lambda _: any("Spring Car Meet, " in t.text for t in hmi.items()), "Spring Car Meet on WeekScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Spring Car Meet, ")
        hmi.wait_for_screen("CalendarEventEditScreen")
        hmi.wait_for(lambda _: any("Files (2)" in t.text for t in hmi.items()), "Files (2) button loaded")
        hmi.wait_idle(from_now=True)
        hmi.shot("cal-04-editor-with-files-btn")

        hmi.select(r"Files \(2\)")
        hmi.wait_for(lambda s: s.side_pane_open, "Event Attachments side pane")
        hmi.wait_idle(from_now=True)
        hmi.expect_text(r"^Add File\.\.\.$")
        hmi.expect_text(r"^View Pictures \(2\)\.\.\.$")
        hmi.expect_text(r"^Play Slideshow \(2\)\.\.\.$")
        hmi.expect_text(r"venue-map\.png")
        hmi.expect_text(r"meet-flyer\.png")
        hmi.shot("cal-05-attachments-pane")

        # 5. Open both calendar event pictures in PhotoCollectionGridScreen
        hmi.select(r"^View Pictures \(2\)\.\.\.$")
        hmi.wait_for_screen("PhotoCollectionGridScreen", timeout_s=15)
        hmi.wait_for(lambda _: any("venue-map.png" in t.text for t in hmi.texts()), "Both calendar photos in grid")
        time.sleep(0.4)
        hmi.wait_idle(from_now=True)
        hmi.shot("cal-06-event-photos-grid")

        # 6. Back to editor -> single attachment ActionRouter pane -> Open... -> ImageViewerScreen
        hmi.select(r"^Back$")
        hmi.wait_for_screen("CalendarEventEditScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Files \(2\)")
        hmi.wait_for(lambda s: s.side_pane_open, "Event Attachments pane (2nd open)")
        hmi.select(r"meet-flyer\.png")
        hmi.wait_for(lambda _: any("Remove Attachment" in t.text for t in hmi.items()), "Single attachment actions pane")
        hmi.wait_idle(from_now=True)
        hmi.expect_text(r"^Open\.\.\.$")
        hmi.expect_text(r"^Save to Folder\.\.\.$")
        hmi.expect_text(r"^Attach to Email\.\.\.$")
        hmi.shot("cal-07-single-attachment-actions")

        hmi.select(r"^Open\.\.\.$")
        hmi.wait_for_screen("ImageViewerScreen", timeout_s=15)
        time.sleep(0.4)
        hmi.wait_idle(from_now=True)
        hmi.shot("cal-08-image-viewer")

        # 7. Return to editor -> mark venue-map.png (index 0) for removal -> Add File... (schedule.txt)
        #    via FileManagerScreen -> verify BOTH staged edits survive the round-trip -> Save!
        hmi.select(r"^Close$")
        hmi.wait_for_screen("CalendarEventEditScreen")
        hmi.wait_for(lambda _: any("Files (2)" in t.text for t in hmi.items()), "Files (2) back on editor")
        hmi.select(r"Files \(2\)")
        hmi.wait_for(lambda s: s.side_pane_open, "Attachments pane for removal")
        hmi.select(r"venue-map\.png")
        hmi.wait_for(lambda _: any("Remove Attachment" in t.text for t in hmi.items()), "venue-map actions")
        hmi.select(r"^Remove Attachment$")
        hmi.wait_for(lambda s: not s.side_pane_open, "Remove closed side pane")
        hmi.clear_notification()
        hmi.wait_for(lambda _: any("Files (1)" in t.text for t in hmi.items()), "Files (1) after marking removal")

        hmi.select(r"Files \(1\)")
        hmi.wait_for(lambda s: s.side_pane_open, "Attachments pane for Add File")
        hmi.select(r"^Add File\.\.\.$")
        hmi.wait_for_screen("FileManagerScreen", timeout_s=15)
        hmi.wait_for(lambda _: any("schedule.txt" in t.text for t in hmi.items()), "schedule.txt visible")
        hmi.wait_idle(from_now=True)
        if not any(t.selected for t in hmi.items()):
            hmi.right(1)
            hmi.wait_idle(from_now=True)
        hmi.select(r"schedule\.txt")
        hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar for schedule.txt")
        hmi.select(r"^Select this file$")
        hmi.wait_for_screen("CalendarEventEditScreen", timeout_s=15)
        hmi.wait_for(lambda _: any("Files (2)" in t.text for t in hmi.items()), "Files (2) after FileManager round-trip")
        hmi.wait_idle(from_now=True)

        hmi.select(r"^Save$")
        hmi.wait_for(lambda _: len(bridge.update_calls) == 2, "Second UpdateEvent RPC received")
        _, added_names, removed_indices = bridge.update_calls[1]
        assert added_names == ["schedule.txt"], bridge.update_calls
        assert removed_indices == [0], bridge.update_calls
    finally:
        target.stop()
        bridge.stop()
