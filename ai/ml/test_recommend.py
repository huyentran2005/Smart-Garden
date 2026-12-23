"""Run from ml/: .venv/Scripts/python -m unittest test_recommend

These tests need no downloaded data and no trained models.
"""

import unittest

import numpy as np
import pandas as pd

import recommend
from build_features import build, clip_soil_delta

LIMITS = recommend.Limits(dry=45, target=65, wet=75, max_dose_ml=500, daily_max_ml=3000)


def forecast(soil, dry_rate=1.0, gain=0.1, doses=np.arange(0.0, 501.0, 25.0)):
    """Linear toy model: soil loses dry_rate per hour, gains `gain` per ml."""
    return pd.DataFrame({h: soil - dry_rate * h + gain * doses for h in (1, 3, 6)}, index=doses)


def readings(hours=30, soil=40.0):
    times = pd.date_range("2026-01-01", periods=hours * 6 + 1, freq="10min", tz="UTC")
    return pd.DataFrame({"recorded_at": times, "temp": 28.0, "air_humidity": 60.0,
                         "light": 5000.0, "soil": soil, "irrigation_ml": 0.0})


class AdviseTest(unittest.TestCase):
    def test_dry_soil_waters_to_target(self):
        advice = recommend.advise(40, forecast(40), LIMITS)
        self.assertEqual(advice.action, "water_now")
        self.assertAlmostEqual(advice.dose_ml, 275)  # 40 - 3 + 27.5 = 64.5

    def test_wet_soil_waits(self):
        self.assertEqual(recommend.advise(70, forecast(70), LIMITS).action, "wait")

    def test_stable_soil_waits(self):
        self.assertEqual(recommend.advise(60, forecast(60), LIMITS).action, "wait")

    def test_drying_soil_warns(self):
        advice = recommend.advise(47, forecast(47), LIMITS)
        self.assertEqual(advice.action, "water_soon")
        self.assertIn("within 3 h", advice.reason)

    def test_dose_never_reaches_wet(self):
        # The soil peaks at +1 h and drains later, so the target is out of reach.
        table = forecast(40)
        table[1] += 20
        dose = recommend.choose_dose(table, LIMITS)
        self.assertLess(table.loc[dose].max(), LIMITS.wet)

    def test_daily_limit(self):
        doses = recommend.dose_grid(LIMITS, watered_today_ml=3000)
        self.assertEqual(doses.tolist(), [0.0])
        advice = recommend.advise(20, forecast(20, doses=doses), LIMITS)
        self.assertEqual((advice.action, advice.dose_ml), ("wait", 0.0))


class FeatureTest(unittest.TestCase):
    def test_limits_come_from_firmware(self):
        limits = recommend.load_limits()
        self.assertLess(limits.dry, limits.target)
        self.assertLess(limits.target, limits.wet)

    def test_current_features_are_complete(self):
        row = recommend.current_features(readings(), longitude=106.7)
        self.assertEqual(len(row), 1)
        self.assertEqual(row["soil"].iloc[0], 40.0)

    def test_short_history_is_rejected(self):
        with self.assertRaises(ValueError):
            recommend.current_features(readings(hours=2), longitude=106.7)

    def test_gap_does_not_shift_history(self):
        data = readings(hours=12)
        data["soil"] = np.arange(len(data), dtype=float) / 6  # +1 point per hour
        data["rain_mm"], data["line"] = 0.0, 1
        hour = data["recorded_at"].dt.hour
        gappy = data[~hour.between(4, 6)]
        rows = build(gappy, 106.7).set_index("recorded_at")["soil_delta_3h"].dropna()
        self.assertGreater(len(rows), 0)
        np.testing.assert_allclose(rows, 3.0)

    def test_clip_soil_delta(self):
        clipped = clip_soil_delta(np.array([95.0, 3.0, 50.0]), np.array([20.0, -9.0, 5.0]))
        np.testing.assert_allclose(clipped, [5.0, -3.0, 5.0])


if __name__ == "__main__":
    unittest.main()
