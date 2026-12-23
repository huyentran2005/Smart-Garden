#include "irrigation_rules.h"
#include "config.h"

#include <math.h>

static_assert(PUMP_FLOW_ML_PER_SEC > 0, "Pump flow must be positive");
static_assert(POT_VOLUME_L > 0 && IRRIGATION_REFERENCE_POT_L > 0,
              "Pot volumes must be positive");

static float clampFloat(float value, float low, float high){
    // Giới hạn số thực trong khoảng từ cận dưới đến cận trên.
    if(value < low) return low;
    if(value > high) return high;
    return value;
}

float irrigation_temperature_factor(float temperature){
    // Tính hệ số lượng nước theo nhiệt độ; dùng hệ số mặc định khi số đo là NaN.
    if(isnan(temperature)) return 1.0f;
    if(temperature < 15.0f) return 0.6f;
    if(temperature < 25.0f) return 1.0f;
    if(temperature < 30.0f) return 1.2f;
    if(temperature <= 35.0f) return 1.4f;
    return 1.5f;
}

float irrigation_humidity_factor(float airHumidity){
    // Tính hệ số lượng nước theo độ ẩm không khí.
    if(isnan(airHumidity)) return 1.0f;
    if(airHumidity < 50.0f) return 1.2f;
    if(airHumidity <= 80.0f) return 1.0f;
    return 0.8f;
}

float irrigation_light_factor(float light){
    // Tính hệ số lượng nước theo ánh sáng, có xử lý số đo thiếu hoặc lỗi.
    if(isnan(light) || light < 0.0f) return 1.0f;
    if(light < 10000.0f) return 0.8f;
    if(light <= 40000.0f) return 1.0f;
    return 1.2f;
}

float irrigation_weather_factor(float temperature, float airHumidity, float light){
    // Nhân các hệ số môi trường rồi giới hạn kết quả theo cấu hình.
    const float factor = irrigation_temperature_factor(temperature) *
                         irrigation_humidity_factor(airHumidity) *
                         irrigation_light_factor(light);
    return clampFloat(factor, IRRIGATION_FACTOR_MIN, IRRIGATION_FACTOR_MAX);
}

static IrrigationDecision hold(IrrigationRule rule){
    // Tạo quyết định không tưới và ghi lại luật dẫn đến quyết định này.
    IrrigationDecision decision;
    decision.water = false;
    decision.rule = rule;
    decision.volumeMl = 0.0f;
    decision.factor = 0.0f;
    return decision;
}

static IrrigationDecision waterWith(IrrigationRule rule, float baseMl,
                                    const IrrigationInputs& in, float dailyRemainingMl){
    // Tính lượng nước theo mức tưới, môi trường, thể tích chậu và hạn mức còn lại.
    const float factor = irrigation_weather_factor(in.temperature, in.airHumidity, in.light);
    const float potScale = POT_VOLUME_L / IRRIGATION_REFERENCE_POT_L;
    float volume = baseMl * potScale * factor;
    if(volume > dailyRemainingMl) volume = dailyRemainingMl;

    IrrigationDecision decision;
    decision.water = true;
    decision.rule = rule;
    decision.volumeMl = volume;
    decision.factor = factor;
    return decision;
}

IrrigationDecision irrigation_evaluate(const IrrigationInputs& in){
    // Xét các luật theo thứ tự ưu tiên để quyết định có tưới không và tưới bao nhiêu.
    // Safety rules first (R1-R3). R4 and R5 depend on session state and are
    // applied by the caller while a session runs.
    if(!in.waterAvailable) return hold(IrrigationRule::NoWater);
    if(!in.soilValid || isnan(in.soilPercent)) return hold(IrrigationRule::SoilSensorFault);

    const float dailyRemainingMl = IRRIGATION_DAILY_MAX_ML - in.usedTodayMl;
    if(dailyRemainingMl < IRRIGATION_MIN_PULSE_ML) return hold(IrrigationRule::DailyLimit);

    const float soil = in.soilPercent;

    if(soil >= SOIL_WET_PERCENT) return hold(IrrigationRule::TooWet);        // R6
    if(soil >= SOIL_TARGET_PERCENT) return hold(IrrigationRule::Adequate);   // R7

    if(soil >= SOIL_DRY_PERCENT){
        // Comparisons with NAN are false, so a failed DHT11 never triggers R8.
        const bool hot = in.temperature > IRRIGATION_HOT_TEMP;
        const bool bright = in.light > IRRIGATION_BRIGHT_LUX;
        if(hot || bright){                                                    // R8
            return waterWith(IrrigationRule::HotOrBright, IRRIGATION_BASE_LIGHT_ML,
                             in, dailyRemainingMl);
        }
        return hold(IrrigationRule::Adequate);                                // R9
    }

    if(soil >= SOIL_CRITICAL_PERCENT){
        if(in.isNight) return hold(IrrigationRule::NightHold);               // R10
        return waterWith(IrrigationRule::Dry, IRRIGATION_BASE_DRY_ML,         // R11
                         in, dailyRemainingMl);
    }

    return waterWith(IrrigationRule::Critical, IRRIGATION_BASE_CRITICAL_ML,  // R12
                     in, dailyRemainingMl);
}

float irrigation_next_pulse_ml(float targetMl, float deliveredMl, float usedTodayMl){
    // Tính lượng nước xung tiếp theo theo mục tiêu còn lại và hạn mức ngày.
    float volume = IRRIGATION_PULSE_MAX_ML;
    const float remaining = targetMl - deliveredMl;
    const float dailyRemaining = IRRIGATION_DAILY_MAX_ML - usedTodayMl;
    if(remaining < volume) volume = remaining;
    if(dailyRemaining < volume) volume = dailyRemaining;
    return volume < IRRIGATION_MIN_PULSE_ML ? 0.0f : volume;
}

unsigned long irrigation_pulse_duration_ms(float volumeMl){
    // Đổi lượng nước cần tưới sang thời gian chạy bơm theo lưu lượng cấu hình.
    if(volumeMl <= 0.0f) return 0;
    return static_cast<unsigned long>(volumeMl * 1000.0f / PUMP_FLOW_ML_PER_SEC + 0.5f);
}

float irrigation_volume_ml(unsigned long runTimeMs){
    // Ước tính lượng nước đã tưới từ thời gian chạy và lưu lượng cấu hình.
    return runTimeMs * PUMP_FLOW_ML_PER_SEC / 1000.0f;
}

bool irrigation_no_response(float deliveredMl, float soilAtStart, float soilNow){
    // Phát hiện đã tưới đủ lượng kiểm tra nhưng độ ẩm tăng ít hơn ngưỡng yêu cầu.
    return deliveredMl >= IRRIGATION_NO_RESPONSE_ML &&
           soilNow - soilAtStart < IRRIGATION_NO_RESPONSE_DELTA;
}

const char* irrigation_rule_name(IrrigationRule rule){
    // Đổi mã luật tưới sang chuỗi tên để nhận biết luật đã áp dụng.
    switch(rule){
        case IrrigationRule::NoWater: return "R1 water tank empty";
        case IrrigationRule::SoilSensorFault: return "R2 soil sensor fault";
        case IrrigationRule::DailyLimit: return "R3 daily water limit reached";
        case IrrigationRule::TooWet: return "R6 soil too wet";
        case IrrigationRule::Adequate: return "R7/R9 soil moisture adequate";
        case IrrigationRule::HotOrBright: return "R8 hot or bright, light watering";
        case IrrigationRule::NightHold: return "R10 night, wait for morning";
        case IrrigationRule::Dry: return "R11 soil dry";
        case IrrigationRule::Critical: return "R12 soil critically dry";
    }
    return "unknown rule";
}
