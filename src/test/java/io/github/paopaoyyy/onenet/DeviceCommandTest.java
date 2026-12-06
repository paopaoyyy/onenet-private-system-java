package io.github.paopaoyyy.onenet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

/** 验证数据进入 SDK 之前的严格协议边界，不连接 OneNET。 */
class DeviceCommandTest {
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(1796567577908L), ZoneOffset.UTC);

    /** 省略采样时间时只取一次服务器时刻，并允许配置平台属性名。 */
    @Test void reportUsesOneTimestampAndCustomMapping() throws Exception {
        var command = DeviceCommand.parse("{\"action\":\"report\",\"temperature\":28.6,\"humidity\":62.3}", CLOCK);
        var properties = command.telemetry().oneJsonProperties(new PropertyMapping("temp", "hum"));
        assertEquals(28.6, properties.getAsJsonObject("temp").get("value").getAsDouble());
        assertEquals(62.3, properties.getAsJsonObject("hum").get("value").getAsDouble());
        assertEquals(1796567577908L, properties.getAsJsonObject("temp").get("time").getAsLong());
        assertEquals(properties.getAsJsonObject("temp").get("time"), properties.getAsJsonObject("hum").get("time"));
    }

    /** 客户端明确提供合法采样时间时保持原值。 */
    @Test void explicitTimestampIsPreserved() throws Exception {
        var command = DeviceCommand.parse("{\"action\":\"report\",\"temperature\":0,\"humidity\":0,\"sampleTime\":1700000000000}", CLOCK);
        assertEquals(1700000000000L, command.telemetry().sampleTime());
    }

    /** 未知字段、重复字段、宽松 JSON、异常类型及超范围数据都必须拒绝。 */
    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "{\"action\":{}}", "{\"action\":\"delete\"}",
            "{\"action\":\"online\",\"action\":\"offline\"}", "{action:'online'}", "{\"action\":\"online\"} {}",
            "{\"action\":\"online\",\"temperature\":1}", "{\"action\":\"report\",\"temperature\":0,\"humidity\":101}",
            "{\"action\":\"report\",\"temperature\":-41,\"humidity\":50}",
            "{\"action\":\"report\",\"temperature\":\"28.6\",\"humidity\":50}",
            "{\"action\":\"report\",\"temperature\":1,\"humidity\":50,\"undefined_property\":1}",
            "{\"action\":\"report\",\"temperature\":1,\"humidity\":50,\"sampleTime\":1796567577908.5}",
            "{\"action\":\"report\",\"temperature\":1e999,\"humidity\":50}"})
    void invalidCommandsAreRejected(String json) {
        assertThrows(Exception.class, () -> DeviceCommand.parse(json, CLOCK));
    }

    /** NaN 与 Infinity 不允许进入数据模型。 */
    @Test void nonFiniteNumbersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Telemetry(Double.NaN, 50, CLOCK.millis()));
        assertThrows(IllegalArgumentException.class, () -> new Telemetry(20, Double.POSITIVE_INFINITY, CLOCK.millis()));
    }

    /** 两项标识符相同会覆盖 JSON 属性，因此配置阶段即拒绝。 */
    @Test void duplicateMappingIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PropertyMapping("same", "same"));
    }

    /** 设备签名资源必须对应当前产品/设备，防止复用旧设备 token。 */
    @Test void mismatchedDeviceTokenIsRejected() {
        Properties p = new Properties();
        p.setProperty("onenet.product.id", "demo-product");
        p.setProperty("onenet.device.name", "room-01");
        p.setProperty("onenet.device.key", "version=2018-10-31&res=products%2Fold%2Fdevices%2Fold&et=4102444800&method=md5&sign=TEST");
        assertFalse(OneNetDeviceAdapter.deviceConfigurationError(p).isEmpty());
    }
}
