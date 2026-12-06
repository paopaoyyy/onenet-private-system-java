package io.github.paopaoyyy.onenet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

/** 统一读取配置：文件提供默认值，环境变量覆盖敏感信息；不会打印配置内容。 */
final class AppConfig {
    /** 工具类不允许实例化。 */
    private AppConfig() {}

    /** 从 UTF-8 文件加载配置，再应用明确列出的环境变量，最后校验本地服务参数。 */
    static Properties load(Path path, Map<String, String> environment) throws IOException {
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        for (String name : new String[]{"local.token", "local.device.id", "onenet.service.id",
                "onenet.instance.name", "onenet.instance.key", "onenet.product.id",
                "onenet.device.name", "onenet.device.key", "onenet.host", "onenet.tls"}) {
            String value = environment.get(name.toUpperCase(java.util.Locale.ROOT).replace('.', '_'));
            if (value != null) properties.setProperty(name, value);
        }
        integer(properties, "server.port", 8090, 1, 65535);
        integer(properties, "onenet.timeout.seconds", 12, 1, 30);
        String token = required(properties, "local.token");
        if (!token.matches("[!-~]{24,256}")) {
            throw new IllegalArgumentException("local.token must contain 24-256 printable ASCII characters without spaces");
        }
        required(properties, "local.device.id");
        PropertyMapping.from(properties);
        return properties;
    }

    /** 读取必填配置；错误信息只包含字段名，不回显输入值。 */
    static String required(Properties properties, String name) {
        String value = properties.getProperty(name, "").trim();
        if (value.isEmpty()) throw new IllegalArgumentException("Missing setting: " + name);
        return value;
    }

    /** 读取有上下界的整数，错误信息仅包含配置名，不回显用户填入的内容。 */
    static int integer(Properties properties, String name, int fallback, int minimum, int maximum) {
        try {
            int value = Integer.parseInt(properties.getProperty(name, Integer.toString(fallback)).trim());
            if (value < minimum || value > maximum) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer between " + minimum + " and " + maximum);
        }
    }
}
