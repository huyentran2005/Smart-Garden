# aiot

Watering logic of the Smart Garden, kept apart from the rest of the firmware.

| Folder | What | Runs on |
| --- | --- | --- |
| `rulebase/` | Rule base that decides when and how much to water (`irrigation_rules.h/.cpp`) and its host tests. Pure C++, no Arduino API. | ESP32, as a PlatformIO library (`symlink://aiot/rulebase` in `platformio.ini`) |
| `ml/` | Soil-moisture forecast model and watering advice (Python). See `ml/README.md`. | PC |

Both read their thresholds from `include/config.h`, so the rules and the model use the same numbers.

Host test for the rule base, from the repo root:

```bash
g++ -std=c++17 -Iinclude -Iaiot/rulebase/include aiot/rulebase/test/test_irrigation_rules.cpp aiot/rulebase/src/irrigation_rules.cpp -o test_irrigation_rules
./test_irrigation_rules
```
