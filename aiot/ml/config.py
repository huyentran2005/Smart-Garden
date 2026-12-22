"""Shared paths and assumptions for the irrigation forecasting pipeline.

Every assumption that maps the public Stuard dataset onto this project is a
named constant here, so it can be changed in one place. See README.md.
"""

from pathlib import Path

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
RAW = DATA / "raw"
STUARD_RAW = RAW / "stuard"
OPEN_METEO_RAW = RAW / "openmeteo_stuard.json"
PROCESSED = DATA / "processed"
CLEAN_CSV = PROCESSED / "stuard_clean.csv"
FEATURES_CSV = PROCESSED / "stuard_features.csv"
MODELS = ROOT / "models"

# Mendeley dataset 10.17632/35wh56287y.1 (CC BY 4.0).
STUARD_ZIP_URL = "https://data.mendeley.com/public-api/zip/35wh56287y/download/1"
STUARD_SHA256 = {
    "README.TXT": "9972f0bf748b3593cbdf5412deb276518029cb9d1dfb54309959883311b68cb2",
    "indicators.csv": "1ece7aea2a87cb8c645762e9579c2032f43338f5eaaf2508ee5be7d3366997c1",
    "stuard_environmental_data.csv": "282c2e5366510416e7e9de8c1750cb67d6c773ce0d985aae54206f50a7743ead",
    "stuard_soil_data.csv": "b6ec194a052863a17c57ad2303e93afe12ea101ffd8773865903e95f2186f9dc",
    "stuard_water_meter_data.csv": "aa128bd3d3fc9ca971326870555c9eadd8f76c054611a87b90bc7c45e591057c",
}

# Experimental field "Azienda Sperimentale Stuard", Parma, Italy.
SITE_LAT = 44.8094
SITE_LON = 10.2732
SEASON_START = "2023-06-28"
SEASON_END = "2023-09-14"

# Line -> share of the Irriframe recommendation (README of the dataset).
LINE_REGIME = {1: 1.0, 2: 0.6, 3: 0.3}

# Resampling grid. The dataset samples every 10 minutes.
FREQ = "10min"
MAX_INTERPOLATE_STEPS = 3  # fill gaps up to 30 minutes

# Soil moisture: dataset reports volumetric water content (VWC, %). The
# project reports a 0-100 % scale calibrated per sensor between
# SOIL_DRY_VALUE and SOIL_WET_VALUE. Each line has its own sensor, so each
# line is mapped with its own percentiles: P_LOW -> 0 %, P_HIGH -> 100 %.
SOIL_P_LOW = 0.01
SOIL_P_HIGH = 0.99
SOIL_SPIKE_VWC = 5.0  # drop points this far from the rolling median
SOIL_STEP_VWC = 2.5   # VWC step per 10 min without water input = sensor fault

# Target setup: one tomato in a 10 L pot, indoors. No rain reaches the pot
# and the project has no outdoor weather in the loop, so rain and ET0 are
# not model inputs. Drying is described by the pot's own sensors instead:
# vapour pressure deficit (DHT11) and light (BH1750).

# Irrigation: field line volumes are scaled to a 10 L pot. Line 1 receives
# the full crop requirement, so its mean daily volume over the irrigation
# period is mapped to POT_DAILY_NEED_ML. Indoors (no wind, less sun) a
# 10 L tomato needs roughly 0.3-0.8 L per day, less than outdoors.
POT_DAILY_NEED_ML = 500.0

# Light: the dataset has no light sensor. Lux is derived from Open-Meteo
# shortwave radiation (W/m2). Daylight gives about 120 lux per W/m2.
# The real pot (sensor_readings_20261220_153758.csv) read 7-83 lux, median
# 28 lux, at 22:00-00:30 local time under room light. No daytime reading
# exists yet, so INDOOR_LIGHT_FACTOR assumes a room away from the window:
# full sun (~900 W/m2, ~108000 lux) gives ~540 lux. Change it when daytime
# readings exist. ROOM_LIGHT_LUX is added from ROOM_LIGHT_HOURS[0] to
# ROOM_LIGHT_HOURS[1] (solar time, wraps past midnight), as measured.
# BH1750 saturates at 65535 lux.
LUX_PER_WM2 = 120.0
INDOOR_LIGHT_FACTOR = 0.005
ROOM_LIGHT_LUX = 40.0
ROOM_LIGHT_HOURS = (18, 1)
BH1750_MAX_LUX = 65535.0

# Rain wets the field but never the indoor pot. A target window is dropped
# when at least RAIN_MIN_MM fell in the RAIN_EXCLUDE_HOURS before it or
# inside it. Drizzle below 1 mm does not reach the sensor at 20 cm.
RAIN_EXCLUDE_HOURS = 24
RAIN_MIN_MM = 1.0

# Forecast horizons (hours) for the soil moisture targets.
HORIZONS_H = (1, 3, 6)

# Time split for evaluation (UTC). The irrigation season ends 2023-08-25;
# the test period includes three irrigation days and the final dry-down.
TRAIN_END = "2023-08-15"

# Second training set: Zenodo 10.5281/zenodo.17217565 (CC BY 4.0), tomato in
# a greenhouse in Harbin (China), 3 seasons 2023-2025, sensors every 30 min.
# It has real light, but no irrigation log, so it only teaches how soil dries
# without water. The 28 GB zip is mostly photos: download_data.py reads only
# the processed sensor workbooks from it with HTTP range requests.
ZENODO_ZIP_URL = ("https://zenodo.org/records/17217565/files/"
                  "2023-2025%20Tomato%20dataset.zip?download=1")
ZENODO_MEMBERS = ("*/processed_data/sensor_data/sensor_data.xlsx", "*/README.md")
ZENODO_RAW = RAW / "zenodo_tomato"
ZENODO_CLEAN_CSV = PROCESSED / "zenodo_clean.csv"
ZENODO_FEATURES_CSV = PROCESSED / "zenodo_features.csv"
ZENODO_LON = 126.63
ZENODO_UTC_OFFSET = "8h"            # timestamps are China Standard Time
# "Light Intensity" has no unit in the dataset. Midday median ~9 and maximum
# ~70 fit klux under greenhouse glass, so it is multiplied by 1000.
ZENODO_LIGHT_TO_LUX = 1000.0
# Drip irrigation is not logged. A soil rise of more than this many VWC
# points in 30 min is unlogged water; it masks targets like rain does.
ZENODO_WATER_STEP_VWC = 2.0
ZENODO_SPIKE_VWC = 5.0
# A series whose p1-p99 soil range is narrower than this is dropped: mapping
# it onto 0-100 % would stretch sensor noise into large moisture changes.
ZENODO_MIN_RANGE_VWC = 15.0
# The 2025 season stays out of training so the reported metrics are
# reproducible: the published models were trained on 2023 and 2024 only.
ZENODO_EXCLUDED_SEASON = "2025"
ZENODO_WEIGHT = 1.0                 # sample weight of Zenodo rows in training

# Firmware constants (soil thresholds, daily limit) used by recommend.py.
FIRMWARE_CONFIG = ROOT.parent.parent / "include" / "config.h"


def firmware_define(name: str) -> float:
    """Numeric value of a #define in the firmware's include/config.h."""
    import re
    text = FIRMWARE_CONFIG.read_text(encoding="utf-8")
    match = re.search(rf"^#define\s+{name}\s+([\d.]+)", text, re.MULTILINE)
    if match is None:
        raise RuntimeError(f"{name} not found in {FIRMWARE_CONFIG}")
    return float(match.group(1))
