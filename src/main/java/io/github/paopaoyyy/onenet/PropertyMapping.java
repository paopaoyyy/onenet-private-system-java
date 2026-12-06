package io.github.paopaoyyy.onenet;

import java.util.Properties;

/** 将温湿度业务含义与平台物模型标识符分开；更换产品时可直接改配置。 */
public record PropertyMapping(String temperature, String humidity) {
    /** 限制标识符格式并禁止两项属性重名，避免覆盖上报数据。 */
    public PropertyMapping {
        if (temperature == null || humidity == null || !temperature.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")
                || !humidity.matches("[A-Za-z_][A-Za-z0-9_]{0,63}") || temperature.equals(humidity)) {
            throw new IllegalArgumentException("Property identifiers must be distinct and contain letters, digits or underscores");
        }
    }

    /** 从配置读取两个属性名；未配置时兼容默认温湿度物模型。 */
    static PropertyMapping from(Properties properties) {
        return new PropertyMapping(properties.getProperty("property.temperature", "private_temp").trim(),
                properties.getProperty("property.humidity", "private_hum").trim());
    }
}
