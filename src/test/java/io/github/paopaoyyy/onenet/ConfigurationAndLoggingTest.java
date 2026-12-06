package io.github.paopaoyyy.onenet;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.cm.heclouds.adapter.config.Config;
import com.github.cm.heclouds.adapter.core.entity.OneJSONRequest;
import com.github.cm.heclouds.adapter.core.logging.LoggerFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** 验证环境变量覆盖、配置边界，以及升级后日志库和 SDK 的离线连接点。 */
class ConfigurationAndLoggingTest {
    @TempDir Path directory;

    /** 环境变量应覆盖文件中的测试口令，不覆盖其他未指定的配置。 */
    @Test void environmentOverridesLocalToken() throws Exception {
        Path file = directory.resolve("test.properties");
        Files.writeString(file, "local.device.id=test-room\nlocal.token=TEST_ONLY_NOT_A_REAL_SECRET_0001\n");
        var props = AppConfig.load(file, Map.of("LOCAL_TOKEN", "TEST_ONLY_NOT_A_REAL_SECRET_0001-override"));
        assertEquals("TEST_ONLY_NOT_A_REAL_SECRET_0001-override", props.getProperty("local.token"));
        assertEquals("test-room", props.getProperty("local.device.id"));
    }

    /** 空口令、短口令及非法端口都必须在启动阶段失败。 */
    @Test void weakOrInvalidConfigurationIsRejected() throws Exception {
        for (String config : new String[]{"local.device.id=test-room\nlocal.token=short\n",
                "local.device.id=test-room\nlocal.token=\n",
                "local.device.id=test-room\nlocal.token=TEST_ONLY_NOT_A_REAL_SECRET_0001\nserver.port=0\n"}) {
            Path file = directory.resolve("test.properties"); Files.writeString(file, config);
            assertThrows(IllegalArgumentException.class, () -> AppConfig.load(file, Map.of()));
        }
    }

    /** SDK 日志必须隐藏敏感值并移除换行，避免日志伪造；不连接任何云端实例。 */
    @Test void sdkLoggerRedactsSecretsAndNewlines() {
        String secret = "TEST_ONLY_NOT_A_REAL_SECRET_0001";
        var sdkLogger = SdkLogging.create(secret);
        Logger logger = (Logger) LoggerFactory.getLogger(SdkLogging.class);
        var capture = new ListAppender<ILoggingEvent>(); capture.start(); logger.addAppender(capture);
        try {
            sdkLogger.logInnerWarn("test", LoggerFormat.Action.INIT, secret + "\r\nforged line");
            String message = capture.list.get(0).getFormattedMessage();
            assertFalse(message.contains(secret)); assertFalse(message.contains("\r")); assertFalse(message.contains("\n"));
            assertTrue(message.contains("[redacted]"));
            assertNotNull(new Config(sdkLogger).name("offline-linkage-test"));
            assertNotNull(new OneJSONRequest(new Telemetry(20, 50, 1796567577908L)
                    .oneJsonProperties(new PropertyMapping("private_temp", "private_hum"))));
            assertNotNull(new javafx.util.Pair<>("product", "device"));
        } finally { logger.detachAppender(capture); capture.stop(); }
    }
}
