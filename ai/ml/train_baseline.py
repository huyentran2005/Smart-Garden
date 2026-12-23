"""Train baseline soil moisture models on the Stuard and Zenodo features.

Usage: python train_baseline.py   (run build_features.py first)

Training data:
- Stuard before config.TRAIN_END: drying and pump irrigation.
- Zenodo, every season except config.ZENODO_EXCLUDED_SEASON: drying only
  (no irrigation log), with real light. Weight config.ZENODO_WEIGHT per row.
  Without zenodo_features.csv the models train on Stuard alone.

For every horizon h the script compares three models of dsoil_{h}h:
- persistence: soil does not change (dsoil = 0)
- ridge: linear regression
- lightgbm: gradient boosting with a physical monotone constraint: more
  planned irrigation never lowers the prediction
on the Stuard test period (from TRAIN_END on).

The LightGBM models are the pre-trained models to fine-tune later on the
project's own data. They go to models/.
"""

import json

import lightgbm as lgb
import numpy as np
import pandas as pd
from sklearn.linear_model import Ridge
from sklearn.metrics import mean_absolute_error
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

import config
from build_features import FEATURES, FUTURE_FEATURES, clip_soil_delta

MONOTONE = {"irrigation_next": 1}
LGB_PARAMS = {
    # Huber: robust to the remaining sensor noise. L1 would fit MAE directly,
    # but LightGBM does not allow monotone constraints with L1.
    "objective": "huber",
    "alpha": 5.0,
    "learning_rate": 0.03,
    "num_leaves": 31,
    "min_child_samples": 50,
    "feature_fraction": 0.8,
    "bagging_fraction": 0.8,
    "bagging_freq": 1,
    "lambda_l2": 1.0,
    "verbose": -1,
    "seed": 42,
}
NUM_ROUNDS = 600


def monotone_constraints(columns: list) -> list:
    constraints = []
    for column in columns:
        prefix = column.rsplit("_", 1)[0]
        constraints.append(MONOTONE.get(prefix, 0))
    return constraints


def columns_for(h: int) -> list:
    return FEATURES + FUTURE_FEATURES[h]


def load_training() -> tuple:
    """Stuard features, and Zenodo features (empty frame when not built)."""
    stuard = pd.read_csv(config.FEATURES_CSV, parse_dates=["recorded_at"])
    if config.ZENODO_FEATURES_CSV.exists():
        zenodo = pd.read_csv(config.ZENODO_FEATURES_CSV, parse_dates=["recorded_at"],
                             dtype={"season": str})
    else:
        zenodo = pd.DataFrame(columns=stuard.columns.tolist() + ["season"])
    return stuard, zenodo


def training_rows(stuard_train: pd.DataFrame, zenodo_train: pd.DataFrame, h: int) -> tuple:
    """Rows with a label for horizon h, and their sample weights."""
    target = f"dsoil_{h}h"
    parts = [stuard_train.dropna(subset=[target]), zenodo_train.dropna(subset=[target])]
    weights = np.concatenate([np.ones(len(parts[0])),
                              np.full(len(parts[1]), config.ZENODO_WEIGHT)])
    return pd.concat(parts, ignore_index=True), weights


def fit_lightgbm(train: pd.DataFrame, h: int, weights=None) -> lgb.Booster:
    columns = columns_for(h)
    params = dict(LGB_PARAMS, monotone_constraints=monotone_constraints(columns))
    data = lgb.Dataset(train[columns], train[f"dsoil_{h}h"], weight=weights)
    return lgb.train(params, data, NUM_ROUNDS)


def predict(model, frame: pd.DataFrame, h: int) -> np.ndarray:
    """Predicted dsoil, kept so that soil(t + h) stays within 0-100 %."""
    return clip_soil_delta(frame["soil"].to_numpy(), model.predict(frame[columns_for(h)]))


def report(name: str, y: pd.Series, prediction: np.ndarray, watered: pd.Series) -> dict:
    mask = watered.to_numpy()
    result = {"mae": float(mean_absolute_error(y, prediction))}
    if mask.any():
        result["mae_irrigated"] = float(mean_absolute_error(y[mask], prediction[mask]))
    if (~mask).any():
        result["mae_dry"] = float(mean_absolute_error(y[~mask], prediction[~mask]))
    parts = [f"  {name:12s} MAE {result['mae']:6.2f}"]
    if "mae_irrigated" in result:
        parts.append(f"irrigated {result['mae_irrigated']:6.2f}")
    if "mae_dry" in result:
        parts.append(f"dry {result['mae_dry']:5.2f}")
    print("   ".join(parts))
    return result


def evaluate(test: pd.DataFrame, h: int, ridge, booster) -> dict:
    target = f"dsoil_{h}h"
    test = test.dropna(subset=[target])
    watered = test[f"irrigation_next_{h}h"] > 0
    print(f"  Stuard test: {len(test)} rows, {int(watered.sum())} irrigated")
    return {
        "rows": len(test),
        "persistence": report("persistence", test[target], np.zeros(len(test)), watered),
        "ridge": report("ridge", test[target], predict(ridge, test, h), watered),
        "lightgbm": report("lightgbm", test[target], predict(booster, test, h), watered),
    }


def main() -> None:
    stuard, zenodo = load_training()
    split = pd.Timestamp(config.TRAIN_END, tz="UTC")
    stuard_test = stuard[stuard["recorded_at"] >= split]
    zenodo_train = zenodo[zenodo["season"] != config.ZENODO_EXCLUDED_SEASON]
    print(f"Stuard: train before {config.TRAIN_END}, {len(stuard_test)} test rows")
    print(f"Zenodo: {len(zenodo_train)} train rows (weight {config.ZENODO_WEIGHT}), "
          f"season {config.ZENODO_EXCLUDED_SEASON} not used")

    config.MODELS.mkdir(parents=True, exist_ok=True)
    metrics = {}
    for h in config.HORIZONS_H:
        target = f"dsoil_{h}h"
        # A train row at t uses soil(t + h) as its label; drop rows whose
        # label lies in the test period.
        stuard_train = stuard[stuard["recorded_at"] < split - pd.Timedelta(hours=h)]
        train, weights = training_rows(stuard_train, zenodo_train, h)
        print(f"\n{target} (soil points, 0-100 scale); {len(train)} train rows")

        ridge = make_pipeline(StandardScaler(), Ridge(alpha=1.0))
        ridge.fit(train[columns_for(h)], train[target], ridge__sample_weight=weights)
        booster = fit_lightgbm(train, h, weights)
        metrics[target] = {"stuard_test": evaluate(stuard_test, h, ridge, booster)}

        # Write through Python: LightGBM's own writer fails on non-ASCII
        # paths such as "Máy tính" on Windows.
        (config.MODELS / f"{target}.txt").write_text(booster.model_to_string(), encoding="utf-8")
        importance = pd.Series(booster.feature_importance("gain"), index=columns_for(h))
        top = (importance / importance.sum()).sort_values(ascending=False).head(5)
        print("  top features:", ", ".join(f"{k} {v:.0%}" for k, v in top.items()))

    metadata = {
        "datasets": [
            "Stuard tomato, Mendeley 10.17632/35wh56287y.1 (CC BY 4.0)",
            "2023-2025 Tomato dataset, Zenodo 10.5281/zenodo.17217565 (CC BY 4.0)",
        ],
        "horizons_h": list(config.HORIZONS_H),
        "features": FEATURES,
        "future_features": {str(h): FUTURE_FEATURES[h] for h in config.HORIZONS_H},
        "target": "dsoil_{h}h = soil(t+h) - soil(t), soil on the project 0-100 % scale",
        "train_end": config.TRAIN_END,
        "zenodo": {
            "train_rows": len(zenodo_train),
            "excluded_season": config.ZENODO_EXCLUDED_SEASON,
            "weight": config.ZENODO_WEIGHT,
            "light_to_lux": config.ZENODO_LIGHT_TO_LUX,
            "water_step_vwc": config.ZENODO_WATER_STEP_VWC,
            "min_range_vwc": config.ZENODO_MIN_RANGE_VWC,
        },
        "metrics": metrics,
        "assumptions": {
            "setup": "indoor 10 L pot; rain and outdoor ET0 not used",
            "pot_daily_need_ml": config.POT_DAILY_NEED_ML,
            "lux_per_wm2": config.LUX_PER_WM2,
            "indoor_light_factor": config.INDOOR_LIGHT_FACTOR,
            "room_light_lux": config.ROOM_LIGHT_LUX,
            "rain_exclude_hours": config.RAIN_EXCLUDE_HOURS,
            "rain_min_mm": config.RAIN_MIN_MM,
            "soil_percentiles": [config.SOIL_P_LOW, config.SOIL_P_HIGH],
            "freq": config.FREQ,
        },
    }
    (config.MODELS / "metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    print(f"\nSaved models and metadata to {config.MODELS}")


if __name__ == "__main__":
    main()
