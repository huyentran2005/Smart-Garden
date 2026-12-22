"""Suggest whether to water the pot now, and how much.

Usage:
  python recommend.py readings.csv --longitude 106.7 [--watered-today-ml 300]
  python recommend.py --demo "2023-08-20 06:00" --line 2

readings.csv holds recent readings of one pot (24 h or more is best, 3 h is
the minimum) with the columns recorded_at (UTC), temp, air_humidity, light,
soil and irrigation_ml. irrigation_ml is the water pumped since the previous
row, 0 when the pump was off.

The script predicts soil moisture for several doses and picks the one that
brings the soil closest to the target. Soil thresholds and the daily limit
come from include/config.h, so the advice uses the same numbers as the
firmware rules. The script only prints advice; it never drives the pump.
"""

import argparse
from dataclasses import dataclass

import lightgbm as lgb
import numpy as np
import pandas as pd

import config
from build_features import FEATURES, FUTURE_FEATURES, build, clip_soil_delta

SENSORS = ["temp", "air_humidity", "light", "soil"]
DOSE_STEP_ML = 25.0
DOSE_HORIZON_H = 3        # horizon used to choose the dose
TIE_POINTS = 1.0          # doses this close to the best count as equal
MIN_HISTORY = pd.Timedelta("3h")
FULL_HISTORY = pd.Timedelta("24h")


@dataclass(frozen=True)
class Limits:
    dry: float
    target: float
    wet: float
    max_dose_ml: float
    daily_max_ml: float


@dataclass(frozen=True)
class Advice:
    action: str           # "water_now", "water_soon" or "wait"
    dose_ml: float
    reason: str


def load_limits() -> Limits:
    value = config.firmware_define
    return Limits(
        dry=value("SOIL_DRY_PERCENT"),
        target=value("SOIL_TARGET_PERCENT"),
        wet=value("SOIL_WET_PERCENT"),
        max_dose_ml=value("IRRIGATION_BASE_CRITICAL_ML"),
        daily_max_ml=value("IRRIGATION_DAILY_MAX_ML"),
    )


def load_models() -> dict:
    # Read through Python: LightGBM cannot open non-ASCII paths on Windows.
    return {h: lgb.Booster(model_str=(config.MODELS / f"dsoil_{h}h.txt")
                           .read_text(encoding="utf-8"))
            for h in config.HORIZONS_H}


def current_features(readings: pd.DataFrame, longitude: float) -> pd.DataFrame:
    """Features at the last reading, as a one-row frame."""
    missing = {"recorded_at", "irrigation_ml", *SENSORS} - set(readings.columns)
    if missing:
        raise ValueError(f"missing columns: {sorted(missing)}")
    readings = readings.copy()
    readings["recorded_at"] = pd.to_datetime(readings["recorded_at"], utc=True)
    history = readings["recorded_at"].max() - readings["recorded_at"].min()
    if history < MIN_HISTORY:
        raise ValueError(f"need at least 3 h of readings, got {history}")
    if history < FULL_HISTORY:
        print(f"warning: only {history} of readings; 24 h features are incomplete")

    bins = readings.set_index("recorded_at").resample(config.FREQ)
    binned = bins[SENSORS].mean().interpolate(limit=config.MAX_INTERPOLATE_STEPS,
                                              limit_area="inside")
    binned["irrigation_ml"] = bins["irrigation_ml"].sum()
    binned["rain_mm"] = 0.0
    binned["line"] = 1
    last = build(binned.reset_index(), longitude).tail(1)
    empty = [c for c in FEATURES if last[c].isna().any()]
    if empty:
        raise ValueError(f"cannot compute {empty}: sensor gap in the last 3 h")
    return last


def predict_soil(models: dict, row: pd.DataFrame, doses: np.ndarray) -> pd.DataFrame:
    """Predicted soil moisture (%) per dose (index) and horizon (columns)."""
    soil = float(row["soil"].iloc[0])
    result = {}
    for h, model in models.items():
        x = pd.concat([row[FEATURES]] * len(doses), ignore_index=True)
        x[f"irrigation_next_{h}h"] = doses
        dsoil = model.predict(x[FEATURES + FUTURE_FEATURES[h]])
        result[h] = soil + clip_soil_delta(np.full(len(doses), soil), dsoil)
    return pd.DataFrame(result, index=doses)


def choose_dose(forecast: pd.DataFrame, limits: Limits) -> float:
    """Smallest dose that gets about as close to the target as possible."""
    candidates = forecast[(forecast.index == 0) | (forecast.max(axis=1) < limits.wet)]
    error = (candidates[DOSE_HORIZON_H] - limits.target).abs()
    return float(error[error <= error.min() + TIE_POINTS].index.min())


def advise(soil: float, forecast: pd.DataFrame, limits: Limits) -> Advice:
    if soil >= limits.target:
        return Advice("wait", 0.0, f"soil {soil:.0f} % is at or above the target "
                                   f"{limits.target:.0f} %")
    dry_path = forecast.loc[0.0]
    if soil >= limits.dry:
        crossing = [h for h in dry_path.index if dry_path[h] < limits.dry]
        if not crossing:
            return Advice("wait", 0.0, f"soil stays above {limits.dry:.0f} % for "
                                       f"{max(dry_path.index)} h without water")
        return Advice("water_soon", choose_dose(forecast, limits),
                      f"soil drops below {limits.dry:.0f} % within {min(crossing)} h")
    if len(forecast) == 1:
        return Advice("wait", 0.0, "soil is dry, but the daily water limit is reached")
    return Advice("water_now", choose_dose(forecast, limits),
                  f"soil {soil:.0f} % is below {limits.dry:.0f} %")


def dose_grid(limits: Limits, watered_today_ml: float) -> np.ndarray:
    left = max(0.0, limits.daily_max_ml - watered_today_ml)
    return np.arange(0.0, min(limits.max_dose_ml, left) + 1e-6, DOSE_STEP_ML)


def demo_readings(time: str, line: int) -> pd.DataFrame:
    clean = pd.read_csv(config.CLEAN_CSV, parse_dates=["recorded_at"])
    end = pd.Timestamp(time, tz="UTC")
    window = clean["recorded_at"].between(end - 3 * FULL_HISTORY, end)
    return clean[window & (clean["line"] == line)]


def main() -> None:
    parser = argparse.ArgumentParser(description="Suggest watering for one pot.")
    parser.add_argument("csv", nargs="?", help="recent readings of the pot")
    parser.add_argument("--longitude", type=float, help="longitude of the pot")
    parser.add_argument("--watered-today-ml", type=float, default=0.0)
    parser.add_argument("--demo", metavar="TIME", help="use the Stuard data up to TIME (UTC)")
    parser.add_argument("--line", type=int, default=1, choices=sorted(config.LINE_REGIME))
    args = parser.parse_args()
    if args.demo:
        readings, longitude = demo_readings(args.demo, args.line), config.SITE_LON
    elif args.csv and args.longitude is not None:
        readings, longitude = pd.read_csv(args.csv), args.longitude
    else:
        parser.error("give a CSV file with --longitude, or --demo TIME")
    if readings.empty:
        parser.error("no readings found")

    limits = load_limits()
    row = current_features(readings, longitude)
    soil = float(row["soil"].iloc[0])
    forecast = predict_soil(load_models(), row, dose_grid(limits, args.watered_today_ml))
    advice = advise(soil, forecast, limits)

    print(f"time {row['recorded_at'].iloc[0]}, soil now {soil:.1f} %")
    rows = {"no water": forecast.loc[0.0]}
    if advice.dose_ml > 0:
        rows[f"{advice.dose_ml:.0f} ml"] = forecast.loc[advice.dose_ml]
    print(pd.DataFrame(rows).T.rename(columns=lambda h: f"+{h} h").round(1).to_string())
    print(f"advice: {advice.action}, {advice.dose_ml:.0f} ml ({advice.reason})")


if __name__ == "__main__":
    main()
