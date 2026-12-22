"""Clean the Stuard dataset and map it onto the Smart-Garden sensor schema.

Usage: python clean_stuard.py   (run download_data.py first)

Output: data/processed/stuard_clean.csv, one row per line per 10 minutes.

Column        Source                                                 Project sensor
------------  -----------------------------------------------------  --------------
recorded_at   10-minute bin start, UTC
line, regime  tomato line 1-3; regime = share of the water requirement
temp          air temperature, deg C (EM500 CO2 device)               DHT11
air_humidity  air humidity, %RH (EM500 CO2 device)                    DHT11
light         MOCK: Open-Meteo shortwave * LUX_PER_WM2 * INDOOR_LIGHT_FACTOR  BH1750
              + ROOM_LIGHT_LUX in the evening
soil          soil VWC mapped per line to 0-100 %                     soil sensor
soil_vwc      original soil VWC, %
irrigation_ml water meter volume scaled to a 10 L pot, per bin        pump
rain_mm       Open-Meteo precipitation, per bin
water_status  MOCK: always 1 (the field supply never runs dry)        float switch
pump_status   1 when irrigation_ml > 0 in the bin
soil_filled   1 when soil was interpolated across a short gap
soil_fault    1 when the soil sensor was disturbed; soil columns are empty
"""

import json

import numpy as np
import pandas as pd

import config
from build_features import solar_hour


def load_csv(name: str) -> pd.DataFrame:
    df = pd.read_csv(config.STUARD_RAW / name, dtype=str, na_values=["NULL"])
    # The CSV files repeat their header line where parts were concatenated.
    df = df[df["id"] != "id"].copy()
    for column in df.columns:
        if column != "device_identifier":
            df[column] = pd.to_numeric(df[column])
    df["recorded_at"] = pd.to_datetime(df["ts_generation"], unit="ms", utc=True)
    df["bin"] = df["recorded_at"].dt.floor(config.FREQ)
    return df


def clean_environment(grid: pd.DatetimeIndex) -> pd.DataFrame:
    env = load_csv("stuard_environmental_data.csv")
    valid = env["temperature"].between(-10, 55) & env["humidity"].between(1, 100)
    print(f"environment: {len(env)} rows, {int((~valid).sum())} out of range dropped")
    binned = env[valid].groupby("bin")[["temperature", "humidity"]].mean().reindex(grid)
    binned = binned.interpolate(limit=config.MAX_INTERPOLATE_STEPS, limit_area="inside")
    return binned.rename(columns={"temperature": "temp", "humidity": "air_humidity"})


def clean_soil(grid: pd.DatetimeIndex) -> dict:
    soil = load_csv("stuard_soil_data.csv").sort_values("recorded_at")
    lines = {}
    for line, group in soil.groupby("line"):
        # A reading of 0 VWC or 0 EC is a sensor dropout.
        dropout = (group["humidity"] <= 0) | (group["electrical_conductivity"] <= 0)
        group = group[~dropout]
        median = group["humidity"].rolling(5, center=True, min_periods=3).median()
        spike = (group["humidity"] - median).abs() > config.SOIL_SPIKE_VWC
        group = group[~spike]
        print(f"soil line {line}: {int(dropout.sum())} dropouts, "
              f"{int(spike.sum())} spikes dropped, {len(group)} rows kept")

        binned = group.groupby("bin")[["humidity"]].mean().reindex(grid)
        missing = binned["humidity"].isna()
        binned = binned.interpolate(limit=config.MAX_INTERPOLATE_STEPS, limit_area="inside")
        binned["soil_filled"] = (missing & binned["humidity"].notna()).astype(int)
        lines[int(line)] = binned.rename(columns={"humidity": "soil_vwc"})
    return lines


def mark_soil_faults(frame: pd.DataFrame) -> pd.Series:
    """Flags soil readings that do not reflect the real water content.

    Without water input, VWC changes by about 0.1 % per 10 minutes. A larger
    step means the sensor was disturbed (for example during field work). A
    drop starts a fault that lasts until water input or a step back up,
    because the sensor reads low until the soil around it is wet again. Each
    step also flags one hour on both sides.
    """
    window = 2 * int(pd.Timedelta("1h") / pd.Timedelta(config.FREQ)) + 1
    water = (frame["irrigation_ml"] > 0) | (frame["rain_mm"] > 0)
    water_near = water.rolling(window, center=True, min_periods=1).max().astype(bool)
    step = frame["soil_vwc"].diff()
    drop = (step < -config.SOIL_STEP_VWC) & ~water_near
    rise = (step > config.SOIL_STEP_VWC) & ~water_near

    fault = np.zeros(len(frame), dtype=bool)
    in_fault = False
    for i, (is_drop, is_rise, has_water) in enumerate(zip(drop, rise, water)):
        if is_drop:
            in_fault = True
        elif in_fault and (is_rise or has_water):
            in_fault = False
        fault[i] = in_fault
    near_step = (drop | rise).rolling(window, center=True, min_periods=1).max().astype(bool)
    return pd.Series(fault, index=frame.index) | near_step


def scale_soil(vwc: pd.Series) -> pd.Series:
    low = vwc.quantile(config.SOIL_P_LOW)
    high = vwc.quantile(config.SOIL_P_HIGH)
    print(f"  VWC {low:.1f} % -> soil 0 %, VWC {high:.1f} % -> soil 100 %")
    return (100.0 * (vwc - low) / (high - low)).clip(0, 100)


def clean_water(grid: pd.DatetimeIndex) -> dict:
    meter = load_csv("stuard_water_meter_data.csv").sort_values("recorded_at")
    volumes = {}
    for line, group in meter.groupby("line"):
        # The meter is cumulative. cummax removes small negative jitter steps.
        cumulative = group.set_index("bin")["current_volume"].cummax()
        cumulative = cumulative.groupby(level=0).last().reindex(grid).ffill().fillna(0)
        volumes[int(line)] = cumulative.diff().fillna(0).clip(lower=0)

    # One scale factor for all lines, from the line with the full requirement,
    # so the 100 / 60 / 30 % ratio between lines is kept.
    daily = volumes[1].resample("1D").sum()
    irrigated = daily[daily > 0]
    season = daily[irrigated.index.min():irrigated.index.max()]
    scale = config.POT_DAILY_NEED_ML / season.mean()
    print(f"water: line 1 averages {season.mean():.0f} units/day over {len(season)} days; "
          f"1 unit -> {scale:.3f} ml in a 10 L pot")
    return {line: volume * scale for line, volume in volumes.items()}


def room_light(grid: pd.DatetimeIndex) -> np.ndarray:
    """MOCK: room light in the evening, ROOM_LIGHT_LUX in ROOM_LIGHT_HOURS."""
    hour = solar_hour(grid.to_series(), config.SITE_LON).to_numpy()
    start, end = config.ROOM_LIGHT_HOURS
    on = (hour >= start) | (hour < end) if start > end else (hour >= start) & (hour < end)
    return np.where(on, config.ROOM_LIGHT_LUX, 0.0)


def load_weather(grid: pd.DatetimeIndex) -> pd.DataFrame:
    raw = json.loads(config.OPEN_METEO_RAW.read_text(encoding="utf-8"))
    hourly = pd.DataFrame(raw["hourly"])
    hourly["time"] = pd.to_datetime(hourly["time"], utc=True)
    hourly = hourly.set_index("time")
    steps_per_hour = pd.Timedelta("1h") / pd.Timedelta(config.FREQ)

    # Open-Meteo precipitation covers the hour before the label. Relabel it
    # to the hour start and spread it evenly over its bins.
    rain = hourly["precipitation"].copy()
    rain.index = rain.index - pd.Timedelta("1h")
    rain = rain.reindex(grid, method="ffill") / steps_per_hour

    # Shortwave radiation is the mean over the hour before the label, so it
    # belongs to the middle of that hour. Interpolate to each bin's middle.
    radiation = hourly["shortwave_radiation"].copy()
    radiation.index = radiation.index - pd.Timedelta("30min")
    middles = grid + pd.Timedelta(config.FREQ) / 2
    radiation = (radiation.reindex(radiation.index.union(middles))
                 .interpolate(method="time").reindex(middles).clip(lower=0))
    light = np.minimum(radiation.to_numpy() * config.LUX_PER_WM2 * config.INDOOR_LIGHT_FACTOR
                       + room_light(grid), config.BH1750_MAX_LUX)

    return pd.DataFrame({
        "light": light,
        "rain_mm": rain.to_numpy(),
    }, index=grid)


def main() -> None:
    grid = pd.date_range(config.SEASON_START, config.SEASON_END, freq=config.FREQ,
                         tz="UTC", inclusive="left", name="recorded_at")
    environment = clean_environment(grid)
    soil = clean_soil(grid)
    water = clean_water(grid)
    weather = load_weather(grid)

    frames = []
    for line, regime in config.LINE_REGIME.items():
        frame = environment.join(weather).join(soil[line])
        frame["irrigation_ml"] = water[line]
        frame["line"] = line
        frame["regime"] = regime

        fault = mark_soil_faults(frame)
        frame["soil_fault"] = fault.astype(int)
        frame.loc[fault, "soil_vwc"] = np.nan
        print(f"line {line}: {int(fault.sum())} soil bins flagged as sensor fault")
        frame["soil"] = scale_soil(frame["soil_vwc"])
        frames.append(frame)
    clean = pd.concat(frames).reset_index()

    # Drop bins before the first and after the last sensor report.
    clean = clean.dropna(subset=["soil", "temp", "air_humidity"], how="all")
    clean["water_status"] = 1
    clean["pump_status"] = (clean["irrigation_ml"] > 0).astype(int)

    columns = ["recorded_at", "line", "regime", "temp", "air_humidity", "light", "soil",
               "soil_vwc", "irrigation_ml", "rain_mm", "water_status", "pump_status", "soil_filled", "soil_fault"]
    clean = clean[columns]
    numeric = clean.select_dtypes("number").columns
    clean[numeric] = clean[numeric].round(3)
    config.PROCESSED.mkdir(parents=True, exist_ok=True)
    clean.to_csv(config.CLEAN_CSV, index=False, date_format="%Y-%m-%dT%H:%M:%SZ")

    print(f"\nWrote {config.CLEAN_CSV} ({len(clean)} rows)")
    missing = clean.isna().sum()
    print("missing values:", missing[missing > 0].to_dict())
    print(clean.groupby("line")[["soil", "irrigation_ml"]].agg(["mean", "sum"]).round(1).to_string())


if __name__ == "__main__":
    main()
