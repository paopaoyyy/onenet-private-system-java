package io.github.paopaoyyy.onenet;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;

/** 严格解析私有 HTTP 协议，不接受未知属性、重复字段或宽松 JSON 语法。 */
record DeviceCommand(String action, Telemetry telemetry) {
    /** 校验操作与采样数据的组合；上线/下线不得附带采样数据。 */
    DeviceCommand {
        if (!Set.of("online", "report", "offline").contains(action)
                || ("report".equals(action) != (telemetry != null))) {
            throw new IllegalArgumentException("Invalid device command");
        }
    }

    /** 解析单个 JSON 对象，按 action 允许字段；Clock 可注入以便验证时间戳行为。 */
    static DeviceCommand parse(String text, Clock clock) throws IOException {
        JsonObject body = readObject(text);
        if (!(body.get("action") instanceof JsonPrimitive actionValue) || !actionValue.isString()) {
            throw new IllegalArgumentException("action is required");
        }
        String action = actionValue.getAsString();
        Set<String> allowed = switch (action) {
            case "online", "offline" -> Set.of("action");
            case "report" -> Set.of("action", "temperature", "humidity", "sampleTime");
            default -> throw new IllegalArgumentException("action must be online, report or offline");
        };
        if (!allowed.containsAll(body.keySet())) throw new IllegalArgumentException("Unknown request field");
        if (!"report".equals(action)) return new DeviceCommand(action, null);
        long time;
        try {
            time = body.has("sampleTime") ? number(body, "sampleTime").getAsBigDecimal().longValueExact() : clock.millis();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("sampleTime must be an integer");
        }
        return new DeviceCommand(action, new Telemetry(number(body, "temperature").getAsDouble(),
                number(body, "humidity").getAsDouble(), time));
    }

    /** 在转换为 JsonObject 前检测重复字段，并拒绝对象之后的额外 JSON 内容。 */
    private static JsonObject readObject(String text) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            if (reader.peek() != JsonToken.BEGIN_OBJECT) throw new IllegalArgumentException("request body must be a JSON object");
            reader.beginObject();
            JsonObject body = new JsonObject();
            Set<String> seen = new HashSet<>();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!seen.add(name)) throw new IllegalArgumentException("Duplicate request field");
                body.add(name, JsonParser.parseReader(reader));
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("Trailing JSON content");
            return body;
        }
    }

    /** 仅接受 JSON 数字，拒绝字符串、布尔值、null 和对象等隐式转换。 */
    private static JsonPrimitive number(JsonObject body, String key) {
        if (!(body.get(key) instanceof JsonPrimitive value) || !value.isNumber()) {
            throw new IllegalArgumentException(key + " must be a JSON number");
        }
        return value;
    }
}
