package io.github.paopaoyyy.onenet;

import java.nio.file.Path;
import java.io.IOException;

/** 程序入口：读取配置 → 鉴权 OneNET 实例 → 启动仅本机可访问的 HTTP 服务。 */
public final class PrivateSystem {
    /** 启动入口不需要实例化。 */
    private PrivateSystem() {}

    /** 无参数读取默认配置，也可传入一个配置路径；失败时以非零退出码结束。 */
    public static void main(String[] args) {
        try {
            if (args.length > 1) throw new IllegalArgumentException("Usage: PrivateSystem [config/local.properties]");
            Path path = Path.of(args.length == 0 ? "config/local.properties" : args[0]);
            System.out.println("Reading configuration: " + path.toAbsolutePath().normalize());
            var properties = AppConfig.load(path, System.getenv());
            var adapter = new OneNetDeviceAdapter(properties, properties.getProperty("local.device.id").trim());
            var server = new DeviceHttpServer(properties, adapter,
                    AppConfig.integer(properties, "server.port", 8090, 1, 65535));
            Runtime.getRuntime().addShutdownHook(new Thread(server::close, "device-service-shutdown"));
            server.start();
            System.out.printf("Device console: http://127.0.0.1:%d/ (OneNET)%n", server.port());
        } catch (IOException | RuntimeException e) {
            // 不打印异常对象或完整配置，防止第三方 SDK 在异常中带入凭据。
            System.err.println("Startup failed (" + e.getClass().getSimpleName()
                    + "). Check configuration, gateway connection and console authentication logs.");
            System.exit(1);
        }
    }
}
