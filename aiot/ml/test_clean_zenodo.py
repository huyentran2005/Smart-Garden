"""Run from aiot/ml: .venv/Scripts/python -m unittest test_clean_zenodo

These tests use synthetic readings only and need no download.
"""

import tempfile
import unittest
from pathlib import Path

import numpy as np
import pandas as pd

import clean_zenodo
import config


def series(n=96, soil=None):
    """One plot, 30-min readings, China Standard Time."""
    times = pd.date_range("2025-05-01 00:00", periods=n, freq="30min")
    soil = np.linspace(60.0, 30.0, n) if soil is None else np.asarray(soil, dtype=float)
    return pd.DataFrame({"season": "2025", "plot": "Process1", "time": times,
                         "temp": 22.0, "air_humidity": 70.0, "light": 9.0, "soil_vwc": soil})


class CleanSeriesTest(unittest.TestCase):
    def test_time_becomes_utc_on_ten_minute_grid(self):
        out = clean_zenodo.clean_series(series(), line=101)
        self.assertEqual(out["recorded_at"].iloc[0], pd.Timestamp("2025-04-30 16:00", tz="UTC"))
        self.assertTrue((out["recorded_at"].diff().dropna() == pd.Timedelta("10min")).all())
        self.assertFalse(out["soil"].isna().any())

    def test_soil_maps_to_project_scale_and_light_to_lux(self):
        out = clean_zenodo.clean_series(series(), line=101)
        self.assertAlmostEqual(out["soil"].max(), 100.0, delta=1.5)
        self.assertAlmostEqual(out["soil"].min(), 0.0, delta=1.5)
        self.assertAlmostEqual(out["light"].iloc[0], 9.0 * config.ZENODO_LIGHT_TO_LUX)
        self.assertTrue((out["irrigation_ml"] == 0).all())

    def test_soil_jump_is_water_event_and_masks_like_rain(self):
        soil = np.linspace(60.0, 30.0, 96)
        soil[50:] += 10.0
        out = clean_zenodo.clean_series(series(soil=soil), line=101)
        self.assertEqual(int(out["water_event"].sum()), 1)
        self.assertGreaterEqual(out.loc[out["water_event"] == 1, "rain_mm"].iloc[0],
                                config.RAIN_MIN_MM)

    def test_dropouts_are_removed(self):
        data = series()
        data.loc[10, ["temp", "air_humidity", "soil_vwc"]] = 0.0
        data.loc[20, "soil_vwc"] = 0.0
        out = clean_zenodo.clean_series(data, line=101)
        self.assertGreater(out["soil_vwc"].min(), 0.0)
        self.assertGreater(out["temp"].min(), 0.0)

    def test_narrow_series_is_dropped(self):
        flat = 65.0 + np.sin(np.arange(96)) * 2
        self.assertIsNone(clean_zenodo.clean_series(series(soil=flat), line=101))


class ReadWorkbooksTest(unittest.TestCase):
    def test_reads_plot_columns_per_season(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp) / "2024" / "2024" / "202409" / "processed_data" / "sensor_data"
            folder.mkdir(parents=True)
            sheet = pd.DataFrame({
                "Time": ["2024/09/01 0:01:33", "2024/09/01 0:31:33"],
                "Air Temperature(Process1)": [20.0, 20.5],
                "Relative Humidity(Process1)": [80.0, 81.0],
                "Light Intensity(Process1)": [0.0, 0.0],
                "CO2(Process1)": [420, 421],
                "Soil Moisture(Process1)": [40.0, 39.9],
                "Soil Temperature(Process1)": [18.0, 18.0],
            })
            with pd.ExcelWriter(folder / "sensor_data.xlsx") as writer:
                sheet.to_excel(writer, sheet_name="2024-09-01", index=False)
            wide = clean_zenodo.read_workbooks(Path(tmp))
        self.assertEqual(len(wide), 2)
        self.assertEqual(set(wide["season"]), {"2024"})
        self.assertEqual(set(wide["plot"]), {"Process1"})
        self.assertEqual(wide["soil_vwc"].tolist(), [40.0, 39.9])


if __name__ == "__main__":
    unittest.main()
