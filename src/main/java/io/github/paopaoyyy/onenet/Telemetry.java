package io.github.paopaoyyy.onenet;

import com.google.gson.JsonObject;

/** 一次不可变采样：温度、湿度与同一个毫秒时间戳；构造时就校验范围。 */
public record Telemetry(double temperature, double humidity, long sampleTime) {
    /** 验证有限数值、物理范围及 13 位毫秒时间戳。 */
    public Telemetry {
        if (!Double.isFinite(temperature) || temperature < -40 || temperature > 125) {
            throw new IllegalArgumentException("temperature must be between -40 and 125");
        }
        if (!Double.isFinite(humidity) || humidity < 0 || humidity > 100) {
            throw new IllegalArgumentException("humidity must be between 0 and 100");
        }
        if (sampleTime < 1_000_000_000_000L || sampleTime > 9_999_999_999_999L) {
            throw new IllegalArgumentException("sampleTime must be a 13-digit Unix timestamp in milliseconds");
        }
    }

    /** 网页字段 temperature/humidity → 平台属性 private_temp/private_hum。 */
    public JsonObject oneJsonProperties(PropertyMapping mapping) {
        JsonObject properties = new JsonObject();
        properties.add(mapping.temperature(), point(temperature));
        properties.add(mapping.humidity(), point(humidity));
        return properties;
    }

    /** OneJSON 每项属性都包含 value 和 time，time 单位是毫秒。 */
    private JsonObject point(double value) {
        JsonObject point = new JsonObject();
        point.addProperty("value", value);
        point.addProperty("time", sampleTime);
        return point;
    }
}
