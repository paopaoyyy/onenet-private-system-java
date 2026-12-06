package io.github.paopaoyyy.onenet;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import com.github.cm.heclouds.adapter.core.logging.ILogger;
import com.github.cm.heclouds.adapter.core.logging.LoggerFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Proxy;
import java.io.IOException;
import ch.qos.logback.core.joran.spi.JoranException;
import java.util.Arrays;
import java.util.stream.Collectors;

/** 将 SDK 日志转交给 Logback，并隐藏凭据，保证 IDEA 与打包运行使用同样的日志配置。 */
final class SdkLogging {
    /** 工具类不创建实例。 */
    private SdkLogging() {}

    /** 初始化固定本地日志配置，适配 SDK 日志接口并遮盖传入的敏感值。 */
    static ILogger create(String... secrets) {
        // 通过资源流读取，兼容 target/classes 目录与 JAR 内部资源。
        try (var stream = SdkLogging.class.getResourceAsStream("/onenet-logback.xml")) {
            if (stream == null) throw new IllegalStateException("Missing onenet-logback.xml");
            var context = (LoggerContext) LoggerFactory.getILoggerFactory();
            context.reset();
            var configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(stream);
        } catch (IOException | JoranException e) {
            throw new IllegalStateException("Unable to initialize logging", e);
        }
        Logger logger = LoggerFactory.getLogger(SdkLogging.class);
        return (ILogger) Proxy.newProxyInstance(ILogger.class.getClassLoader(), new Class<?>[]{ILogger.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "OneNET SDK logger";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    // SDK 的 INFO 可能打印含 instanceKey 的完整配置，因此跳过这些日志。
                    if (method.getName().endsWith("Info")) return null;
                    String message = Arrays.stream(args == null ? new Object[0] : args)
                            .filter(value -> value != null)
                            .map(value -> value instanceof Throwable error
                                    ? error.getClass().getSimpleName() : value.toString())
                            .collect(Collectors.joining(" "));
                    for (String secret : secrets) {
                        if (secret != null && !secret.isBlank()) message = message.replace(secret, "[redacted]");
                    }
                    // 去掉换行符，防止 SDK 外部消息伪造下一条日志。
                    message = message.replace('\r', '_').replace('\n', '_');
                    if (method.getName().endsWith("Error")) logger.error("{}", message);
                    else logger.warn("{}", message);
                    if (method.getName().equals("logCtrlConnError") && args != null && args.length > 1 && args[1] == LoggerFormat.Action.INIT) {
                        // 拦截 SDK 鉴权失败后的 exit(0)，交给主程序以失败退出码结束。
                        throw new IllegalStateException("OneNET instance connection failed. Verify service ID, instance name and current instance Key in the console.");
                    }
                    return null;
                });
    }
}
