"""Build model features and soil moisture targets from the cleaned data.

Usage: python build_features.py   (run clean_stuard.py and clean_zenodo.py first)

Each row describes one line at time t. The model predicts the change of
soil moisture dsoil_{h}h = soil(t + h) - soil(t) for every horizon h.

The target is an indoor pot, so every feature comes from the ESP32 itself:
- current sensors: soil, temp, air_humidity, light
- drying demand: vapour pressure deficit (VPD) from temp and air_humidity,
  now and as a 24 h mean, and the 24 h mean light
- recent history: soil trend and past irrigation
- decision for the horizon: planned irrigation (the pump command)

Rain and outdoor ET0 are not inputs. Rain never reaches the indoor pot, so
targets with rain in the RAIN_EXCLUDE_HOURS before t or inside the horizon
are dropped: the model learns only how soil dries and takes up pump water.

Solar time replaces clock time, so the feature means the same thing in
Parma (dataset) and in Vietnam (project): set the longitude when the
features are built from the project's own data.
"""

import numpy as np
import pandas as pd

import config

STEPS_PER_HOUR = int(pd.Timedelta("1h") / pd.Timedelta(config.FREQ))

FEATURES = [
    "soil", "soil_delta_1h", "soil_delta_3h",
    "temp", "air_humidity", "light",
    "solar_hour_sin", "solar_hour_cos",
    "irrigation_past_1h", "irrigation_past_6h", "irrigation_past_24h",
    "hours_since_irrigation",
    "vpd_kpa", "vpd_mean_24h", "light_mean_24h",
]
FUTURE_FEATURES = {h: [f"irrigation_next_{h}h"] for h in config.HORIZONS_H}
MAX_HOURS_SINCE_IRRIGATION = 72.0


def past_sum(series: pd.Series, hours: int) -> pd.Series:
    return series.rolling(hours * STEPS_PER_HOUR, min_periods=1).sum()


def next_sum(series: pd.Series, hours: int) -> pd.Series:
    """Sum over (t, t + hours]."""
    steps = hours * STEPS_PER_HOUR
    return series[::-1].rolling(steps, min_periods=steps).sum()[::-1].shift(-1)


def hours_since(event: pd.Series) -> pd.Series:
    steps = pd.Series(np.arange(len(event)), index=event.index, dtype=float)
    last = steps.where(event).ffill()
    hours = (steps - last) / STEPS_PER_HOUR
    return hours.fillna(MAX_HOURS_SINCE_IRRIGATION).clip(upper=MAX_HOURS_SINCE_IRRIGATION)


def past_mean(series: pd.Series, hours: int) -> pd.Series:
    return series.rolling(hours * STEPS_PER_HOUR, min_periods=STEPS_PER_HOUR).mean()


def vpd_kpa(temp: pd.Series, air_humidity: pd.Series) -> pd.Series:
    """Vapour pressure deficit (kPa), Tetens formula as in FAO-56."""
    saturation = 0.6108 * np.exp(17.27 * temp / (temp + 237.3))
    return saturation * (1.0 - air_humidity.clip(0, 100) / 100.0)


def solar_hour(times: pd.Series, longitude: float) -> pd.Series:
    utc_hours = times.dt.hour + times.dt.minute / 60.0
    return (utc_hours + longitude / 15.0) % 24.0


def clip_soil_delta(soil: np.ndarray, dsoil: np.ndarray) -> np.ndarray:
    """Keep predicted soil(t + h) = soil(t) + dsoil within [0, 100] %."""
    return np.clip(soil + dsoil, 0.0, 100.0) - soil


def reindex_regular(frame: pd.DataFrame) -> pd.DataFrame:
    """Place one line on an unbroken config.FREQ grid so shifts match real time."""
    frame = frame.sort_values("recorded_at")
    line_id = frame["line"].iloc[0]
    times = frame["recorded_at"]
    if times.duplicated().any():
        numeric_cols = [c for c in frame.columns if c not in ("recorded_at", "line")]
        frame = frame.groupby("recorded_at", as_index=False)[numeric_cols].mean()
        times = frame["recorded_at"]
    grid = pd.date_range(times.min(), times.max(), freq=config.FREQ, name="recorded_at")
    frame = frame.set_index("recorded_at").reindex(grid).reset_index()
    frame["line"] = line_id
    return frame


def line_features(frame: pd.DataFrame, longitude: float) -> pd.DataFrame:
    frame = reindex_regular(frame)
    out = frame[["recorded_at", "line", "soil", "temp", "air_humidity", "light"]].copy()

    out["soil_delta_1h"] = frame["soil"] - frame["soil"].shift(STEPS_PER_HOUR)
    out["soil_delta_3h"] = frame["soil"] - frame["soil"].shift(3 * STEPS_PER_HOUR)

    hour = solar_hour(frame["recorded_at"], longitude)
    out["solar_hour_sin"] = np.sin(2 * np.pi * hour / 24.0)
    out["solar_hour_cos"] = np.cos(2 * np.pi * hour / 24.0)

    irrigation = frame["irrigation_ml"]
    for hours in (1, 6, 24):
        out[f"irrigation_past_{hours}h"] = past_sum(irrigation, hours)
    out["hours_since_irrigation"] = hours_since(irrigation > 0)
    vpd = vpd_kpa(frame["temp"], frame["air_humidity"])
    out["vpd_kpa"] = vpd
    out["vpd_mean_24h"] = past_mean(vpd, 24)
    out["light_mean_24h"] = past_mean(frame["light"], 24)

    # A target is valid only when every soil reading in (t, t + h] is valid,
    # so a sensor fault inside the horizon does not leak into the label, and
    # when no rain fell shortly before or inside the horizon (indoor pot).
    missing = frame["soil"].isna().astype(float)
    rain_before = past_sum(frame["rain_mm"], config.RAIN_EXCLUDE_HOURS)
    for h in config.HORIZONS_H:
        out[f"irrigation_next_{h}h"] = next_sum(irrigation, h)
        dry = ((rain_before < config.RAIN_MIN_MM)
               & (next_sum(frame["rain_mm"], h) < config.RAIN_MIN_MM))
        target = frame["soil"].shift(-h * STEPS_PER_HOUR) - frame["soil"]
        out[f"dsoil_{h}h"] = target.where((next_sum(missing, h) == 0) & dry)
    return out


def build(clean: pd.DataFrame, longitude: float) -> pd.DataFrame:
    frames = [line_features(group, longitude) for _, group in clean.groupby("line")]
    return pd.concat(frames, ignore_index=True)


DATASETS = (
    # name, cleaned input, features output, longitude
    ("Stuard", config.CLEAN_CSV, config.FEATURES_CSV, config.SITE_LON),
    ("Zenodo", config.ZENODO_CLEAN_CSV, config.ZENODO_FEATURES_CSV, config.ZENODO_LON),
)


def build_dataset(name: str, clean_csv, features_csv, longitude: float) -> None:
    clean = pd.read_csv(clean_csv, parse_dates=["recorded_at"])
    features = build(clean, longitude)
    if "season" in clean.columns:
        features["season"] = features["line"].map(clean.groupby("line")["season"].first())
    targets = [f"dsoil_{h}h" for h in config.HORIZONS_H]
    before = len(features)
    # A row is kept when it has every feature and at least one target.
    features = features.dropna(subset=FEATURES).dropna(subset=targets, how="all")
    print(f"{name}: {before} rows, {len(features)} rows with features and a target")

    config.PROCESSED.mkdir(parents=True, exist_ok=True)
    numeric = features.select_dtypes("number").columns
    features[numeric] = features[numeric].round(4)
    features.to_csv(features_csv, index=False, date_format="%Y-%m-%dT%H:%M:%SZ")
    print(f"Wrote {features_csv}")

    # Sanity check: irrigation should raise soil moisture, dry hours lower it.
    for h in config.HORIZONS_H:
        target = f"dsoil_{h}h"
        watered = features[f"irrigation_next_{h}h"] > 0
        print(f"  {target}: mean {features.loc[watered, target].mean():+.2f} "
              f"with irrigation ({int(features.loc[watered, target].notna().sum())} rows), "
              f"{features.loc[~watered, target].mean():+.2f} without "
              f"({int(features.loc[~watered, target].notna().sum())} rows)")


def main() -> None:
    for name, clean_csv, features_csv, longitude in DATASETS:
        if not clean_csv.exists():
            print(f"{name}: {clean_csv} not found, skipped")
            continue
        build_dataset(name, clean_csv, features_csv, longitude)


if __name__ == "__main__":
    main()
