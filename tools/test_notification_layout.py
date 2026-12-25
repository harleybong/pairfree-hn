"""Layout audit for the status notification RemoteViews.

A real expanded notification cut the learned forecast at the bottom and
truncated the modes pill ("Desligado · Modo jogo: li…"): the pill sat in
the narrow column beside the drawing on one line, and the whole custom
view was taller than the expanded shade allows. These tests pin the fix:
the pill on its own full-width row wrapping/shrinking over two lines, the
forecast whole over two lines, and a worst-case height budget (two lines
each for name, battery line, pill and forecast) inside the expanded cap,
with the longest mode/forecast strings of the three languages fitting.
"""

import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "android/app/src/main/res"
A = "{http://schemas.android.com/apk/res/android}"


def layout(name):
    return ET.parse(RES / "layout" / name).getroot()


def by_id(root, view_id):
    for el in root.iter():
        if el.get(A + "id") == f"@+id/{view_id}":
            return el
    raise AssertionError(f"{view_id} not found")


def parent_of(root, view_id):
    for el in root.iter():
        for child in el:
            if child.get(A + "id") == f"@+id/{view_id}":
                return el
    raise AssertionError(f"{view_id} has no parent")


def num(el, attr):
    raw = el.get(A + attr)
    assert raw is not None, f"missing {attr}"
    return float(re.match(r"([\d.]+)", raw).group(1))


def strings(folder):
    root = ET.parse(RES / folder / "strings.xml").getroot()
    return {el.get("name"): "".join(el.itertext()) for el in root if el.tag == "string"}


class ExpandedNew(unittest.TestCase):
    def setUp(self):
        self.root = layout("status_notification_big_new.xml")

    def test_no_own_header(self):
        # The decorated style already draws the Sonin header; a second one
        # inside the custom view spent height the forecast needed.
        ids = [el.get(A + "id") for el in self.root.iter()]
        self.assertNotIn("@+id/status_header", ids)

    def test_pill_own_row_wraps_and_shrinks(self):
        pill = by_id(self.root, "status_pill")
        # Direct child of the root: full width available, not the narrow
        # column beside the drawing where it truncated.
        self.assertIs(parent_of(self.root, "status_pill"), self.root)
        self.assertGreaterEqual(int(pill.get(A + "maxLines")), 2)
        self.assertEqual(pill.get(A + "autoSizeTextType"), "uniform")
        self.assertLessEqual(num(pill, "autoSizeMinTextSize"), 9)

    def test_forecast_whole_two_lines(self):
        forecast = by_id(self.root, "status_forecast")
        self.assertGreaterEqual(int(forecast.get(A + "maxLines")), 2)
        self.assertEqual(forecast.get(A + "autoSizeTextType"), "uniform")

    def test_long_name_and_battery_two_lines(self):
        for view_id in ("status_title", "status_battery"):
            el = by_id(self.root, view_id)
            self.assertGreaterEqual(int(el.get(A + "maxLines")), 2, view_id)
            self.assertEqual(el.get(A + "autoSizeTextType"), "uniform", view_id)

    def test_worst_case_height_budget(self):
        # Line height ~1.25x text size; two lines for name, battery line,
        # pill and forecast, one card row, all paddings and margins read
        # from the layout itself. The expanded shade caps the custom view
        # around 256dp; the old layout measured ~297dp in this model and
        # ~246dp even with one line each, which is where the forecast cut.
        def line(view_id, lines=1):
            return lines * num(by_id(self.root, view_id), "textSize") * 1.25

        padding = 2 * num(self.root, "padding")
        drawing = num(by_id(self.root, "status_drawing"), "layout_height")
        name_block = line("status_title", 2) + num(by_id(self.root, "status_battery"), "layout_marginTop") + line("status_battery", 2)
        top = max(drawing, name_block)
        pill = by_id(self.root, "status_pill")
        pill_h = num(pill, "layout_marginTop") + line("status_pill", 2) + num(pill, "paddingTop") + num(pill, "paddingBottom")
        card = by_id(self.root, "status_row_left")
        cards_row = parent_of(self.root, "status_row_left")
        card_h = (
            num(cards_row, "layout_marginTop")
            + num(card, "paddingTop") + num(card, "paddingBottom")
            + line("status_value_left")
            + num(by_id(self.root, "status_label_left"), "layout_marginTop") + line("status_label_left")
            + num(by_id(self.root, "status_bar_left"), "layout_marginTop")
            + num(by_id(self.root, "status_bar_left"), "layout_height")
        )
        forecast = by_id(self.root, "status_forecast")
        forecast_h = num(forecast, "layout_marginTop") + line("status_forecast", 2)
        total = padding + top + pill_h + card_h + forecast_h
        self.assertLessEqual(total, 256, f"worst-case expanded height {total:.0f}dp")


class CollapsedAndOld(unittest.TestCase):
    def test_collapsed_pill_bounded_two_lines(self):
        root = layout("status_notification_new.xml")
        pill = by_id(root, "status_pill")
        self.assertGreaterEqual(int(pill.get(A + "maxLines")), 2)
        self.assertIsNotNone(pill.get(A + "maxWidth"))
        self.assertEqual(pill.get(A + "autoSizeTextType"), "uniform")

    def test_old_expanded_modes_two_lines(self):
        root = layout("status_notification_big.xml")
        self.assertGreaterEqual(int(by_id(root, "status_modes").get(A + "maxLines")), 2)


class ThreeLanguagesFit(unittest.TestCase):
    """The longest pill/forecast each language can compose fits two lines
    of a 360dp-wide shade at the pill's autosize floor."""

    def test_pill_and_forecast_texts_fit(self):
        # ~0.55em average glyph width for bold text; inner width is the
        # shade minus root padding and pill padding.
        inner = 360 - 2 * 12 - 2 * 10
        for folder in ("values", "values-pt-rBR", "values-es"):
            s = strings(folder)
            pill = "  ·  ".join([
                s["anc_transparency"], s["status_game_is_on"],
                s["status_toggle_on"].replace("%1$s", s["profile_multipoint"]),
                s["status_toggle_on"].replace("%1$s", s["ldac"]),
                s["battery_last_reading_today"].replace("%1$s", "23:59"),
            ])
            # At the 8sp autosize floor.
            self.assertLessEqual(len(pill) * 8 * 0.55, 2 * inner, f"{folder} pill: {pill}")
            for key in ("notification_forecast", "battery_forecast_full"):
                text = s[key].replace("%1$s", "12 h 59 min")
                self.assertLessEqual(len(text) * 10 * 0.55, 2 * (360 - 2 * 12), f"{folder} {key}: {text}")


if __name__ == "__main__":
    unittest.main()
