"""Clean the Zenodo greenhouse tomato sensors and map them onto the schema.

Usage: python clean_zenodo.py   (run download_data.py first)

Input: data/raw/zenodo_tomato/<season>/.../processed_data/sensor_data/
sensor_data.xlsx, one sheet per day, one row per 30 min, columns
"Time" and "<variable>(<plot>)" for 5-7 plots (fertilisation treatments).

Output: data/processed/zenodo_clean.csv, one row per plot per 10 minutes:

Column         Source
-------------  -------------------------------------------------------------
recorded_at    UTC (the source is China Standard Time, ZENODO_UTC_OFFSET)
line           101, 102, ... one per season and plot
season, plot   from the folder name and the column name
temp           Air Temperature, deg C
air_humidity   Relative Humidity, %
light          Light Intensity x ZENODO_LIGHT_TO_LUX (unit not stated)
soil           Soil Moisture mapped per series: p1 -> 0 %, p99 -> 100 %
soil_vwc       Soil Moisture as published (looks like VWC, %)
irrigation_ml  0: drip irrigation is not logged
water_event    1 where soil rose more than ZENODO_WATER_STEP_VWC in 30 min
rain_mm        = water_event. build_features drops targets near "rain", so
               the model never learns from windows with unlogged water.

Cleaning: rows where temperature and humidity are both 0 are logger
dropouts; any other 0 temperature, humidity or soil is a failed read; soil
points more than ZENODO_SPIKE_VWC from the rolling median are glitches.
Series with a soil range below ZENODO_MIN_RANGE_VWC are dropped. The 30-min
readings are interpolated onto the 10-min grid only between two readings.
"""

import re
from pathlib import Path

import numpy as np
import pandas as pd

import config

VARIABLES = {
    "Air Temperature": "temp",
    "Relative Humidity": "air_humidity",
    "Light Intensity": "light",
    "Soil Moisture": "soil_vwc",
}
COLUMN = re.compile(r"^\s*(.+?)\s*\((.+)\)\s*$")


def read_workbooks(raw: Path) -> pd.DataFrame:
    """All sensor workbooks as one frame: season, plot, time, sensor columns."""
    parts = []
    for path in sorted(raw.glob("*/**/processed_data/sensor_data/sensor_data.xlsx")):
        season = path.relative_to(raw).parts[0]
        for sheet in pd.read_excel(path, sheet_name=None).values():
            times = pd.to_datetime(sheet.iloc[:, 0].astype(str), errors="coerce", format="mixed")
            for column in sheet.columns[1:]:
                match = COLUMN.match(str(column))
                if match is None or match.group(1) not in VARIABLES:
                    continue
                parts.append(pd.DataFrame({
                    "season": season,
                    "plot": match.group(2),
                    "time": times,
                    "variable": VARIABLES[match.group(1)],
                    "value": pd.to_numeric(sheet[column], errors="coerce"),
                }))
    if not parts:
        raise FileNotFoundError(f"no sensor_data.xlsx under {raw}; run download_data.py")
    long = pd.concat(parts, ignore_index=True).dropna(subset=["time"])
    wide = long.pivot_table(index=["season", "plot", "time"], columns="variable",
                            values="value", aggfunc="mean").reset_index()
    return wide.rename_axis(columns=None)


def clean_series(series: pd.DataFrame, line: int) -> pd.DataFrame | None:
    """One season and plot on the 10-min grid, or None when unusable."""
    g = series.sort_values("time").drop_duplicates("time").copy()
    g = g[~((g["temp"] <= 0) & (g["air_humidity"] <= 0))]
    for column in ("temp", "air_humidity", "soil_vwc"):
        g.loc[g[column] <= 0, column] = np.nan
    median = g["soil_vwc"].rolling(5, center=True, min_periods=3).median()
    g.loc[(g["soil_vwc"] - median).abs() > config.ZENODO_SPIKE_VWC, "soil_vwc"] = np.nan

    low, high = g["soil_vwc"].quantile([config.SOIL_P_LOW, config.SOIL_P_HIGH])
    if not high - low >= config.ZENODO_MIN_RANGE_VWC:
        return None
    g["soil"] = (100.0 * (g["soil_vwc"] - low) / (high - low)).clip(0, 100)
    g["water_event"] = (g["soil_vwc"].diff() > config.ZENODO_WATER_STEP_VWC).astype(float)
    g["light"] = g["light"] * config.ZENODO_LIGHT_TO_LUX

    utc = (g["time"] - pd.Timedelta(config.ZENODO_UTC_OFFSET)).dt.tz_localize("UTC")
    sensors = ["temp", "air_humidity", "light", "soil", "soil_vwc"]
    readings = g.set_index(utc.dt.round(config.FREQ))[sensors + ["water_event"]]
    readings = readings.groupby(level=0).agg({**{s: "mean" for s in sensors},
                                              "water_event": "max"})
    grid = pd.date_range(readings.index.min(), readings.index.max(), freq=config.FREQ,
                         name="recorded_at")
    out = readings.reindex(grid)
    steps = int(pd.Timedelta("30min") / pd.Timedelta(config.FREQ)) - 1
    out[sensors] = out[sensors].interpolate(method="time", limit=steps, limit_area="inside")
    out["water_event"] = out["water_event"].fillna(0.0)
    out["rain_mm"] = out["water_event"]
    out["irrigation_ml"] = 0.0
    out["line"] = line
    out["season"] = str(series["season"].iloc[0])
    out["plot"] = str(series["plot"].iloc[0])
    return out.reset_index()


def main() -> None:
    wide = read_workbooks(config.ZENODO_RAW)
    frames = []
    for line, ((season, plot), series) in enumerate(wide.groupby(["season", "plot"]), start=101):
        cleaned = clean_series(series, line)
        if cleaned is None:
            print(f"{season} {plot}: dropped, soil range below {config.ZENODO_MIN_RANGE_VWC} VWC")
            continue
        print(f"{season} {plot} -> line {line}: {int(cleaned['soil'].notna().sum())} bins, "
              f"{int(cleaned['water_event'].sum())} unlogged watering events")
        frames.append(cleaned)
    clean = pd.concat(frames, ignore_index=True)

    columns = ["recorded_at", "line", "season", "plot", "temp", "air_humidity", "light", "soil",
               "soil_vwc", "irrigation_ml", "rain_mm", "water_event"]
    clean = clean[columns]
    numeric = clean.select_dtypes("number").columns
    clean[numeric] = clean[numeric].round(3)
    config.PROCESSED.mkdir(parents=True, exist_ok=True)
    clean.to_csv(config.ZENODO_CLEAN_CSV, index=False, date_format="%Y-%m-%dT%H:%M:%SZ")
    print(f"\nWrote {config.ZENODO_CLEAN_CSV} ({len(clean)} rows, {len(frames)} series)")


if __name__ == "__main__":
    main()
