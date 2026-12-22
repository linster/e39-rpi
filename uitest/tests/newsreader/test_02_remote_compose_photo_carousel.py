"""Headless uitest for generic RemoteCompose embedded BitmapData + StateLayout
in-document photo carousel and payload_mxc_uri card loading (#229).
"""


def _open_newsreader(hmi):
    """Navigate Main Menu -> More Apps... -> Newsreader via rotary knob."""
    hmi.go_root()
    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")
    hmi.select(r"More Apps")
    hmi.wait_for_screen("SnootPhoneMainMenu")
    hmi.select(r"^Newsreader$")
    hmi.wait_for_screen("NewsreaderHomeScreen")


def test_remote_compose_photo_carousel_prev_next_knob(hmi):
    _open_newsreader(hmi)
    hmi.wait_idle(from_now=True)

    # Left menu: 0=Go Back, 1=↓ Next Article, 2=↑ Prev Article, 3=Poll, 4=Room, 5=Settings.
    # Step to article #2 (sample real-estate photo-carousel .rc card loaded via payload_mxc_uri).
    hmi.right(1)
    hmi.press()
    hmi.wait_for(
        lambda s: any("1/3 Front Exterior" in t.text for t in hmi.texts()),
        "RemoteCompose photo carousel slide 1/3",
        timeout_s=15,
    )
    hmi.wait_idle(from_now=True)
    hmi.shot("01-carousel-photo-1")

    texts_1 = [t.text for t in hmi.texts()]
    assert any("42 Maple Grove Rd" in t for t in texts_1), f"Missing listing address: {texts_1}"
    assert any("$789,900" in t for t in texts_1), f"Missing listing price: {texts_1}"
    assert any("1/3 Front Exterior" in t for t in texts_1), f"Missing slide 1 caption: {texts_1}"

    # Focus is currently on index 1 (↓ Next Article).
    # Rotate right 6 steps -> 2=↑ Prev, 3=Poll, 4=Room, 5=Settings, 6=◀ (Prev photo), 7=▶ (Next photo).
    hmi.right(6)
    hmi.press()
    hmi.wait_for(
        lambda s: any("2/3 Kitchen & Island" in t.text for t in hmi.texts()),
        "RemoteCompose photo carousel slide 2/3 after Next click",
        timeout_s=10,
    )
    hmi.wait_idle(from_now=True)
    hmi.shot("02-carousel-photo-2")

    # Focus remains on ▶ (index 7): press again -> slide 3/3 Backyard Patio
    hmi.press()
    hmi.wait_for(
        lambda s: any("3/3 Backyard Patio" in t.text for t in hmi.texts()),
        "RemoteCompose photo carousel slide 3/3 after second Next click",
        timeout_s=10,
    )
    hmi.wait_idle(from_now=True)
    hmi.shot("03-carousel-photo-3")

    # Rotate left 1 step to ◀ (index 6) and press -> back to slide 2/3
    hmi.left(1)
    hmi.press()
    hmi.wait_for(
        lambda s: any("2/3 Kitchen & Island" in t.text for t in hmi.texts()),
        "RemoteCompose photo carousel back to slide 2/3 after Prev click",
        timeout_s=10,
    )
    hmi.wait_idle(from_now=True)
    hmi.shot("04-carousel-prev-back-to-2")
