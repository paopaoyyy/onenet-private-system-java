package io.github.paopaoyyy.onenet;

import com.github.cm.heclouds.adapter.api.AdapterApi;
import com.github.cm.heclouds.adapter.config.Config;
import com.github.cm.heclouds.adapter.config.IDeviceConfig;
import com.github.cm.heclouds.adapter.core.entity.Device;
import com.github.cm.heclouds.adapter.core.entity.OneJSONRequest;
import com.github.cm.heclouds.adapter.core.entity.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Properties;
import java.util.Base64;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * OneNET 泛协议适配层：把本地设备 room-01 映射为配置中的云端产品和设备。
 * 实例凭据负责建立 SDK 通道，设备凭据负责代理设备上线；二者来源不同。
 * 本类只做云端接入，不处理网页、HTTP 或本地口令。
 */
final class OneNetDeviceAdapter implements DeviceAdapter {
    private static final Logger LOG = LoggerFactory.getLogger(OneNetDeviceAdapter.class);
    private final PropertyMapping mapping;
    private final int timeoutSeconds;
    private final Device device;
    private final AdapterApi api;

    /** 初始化 SDK 并完成实例鉴权；设备上线仍需用户点击“设备上线”。 */
    OneNetDeviceAdapter(Properties props, String localDeviceId) {
        mapping = PropertyMapping.from(props);
        timeoutSeconds = AppConfig.integer(props, "onenet.timeout.seconds", 12, 1, 30);
        String error = deviceConfigurationError(props);
        if (!error.isEmpty()) throw new IllegalArgumentException(error);
        device = configuredDevice(props);

        String host = AppConfig.required(props, "onenet.host");
        String serviceId = AppConfig.required(props, "onenet.service.id");
        String instanceName = AppConfig.required(props, "onenet.instance.name");
        String instanceKey = AppConfig.required(props, "onenet.instance.key");
        validateKey(instanceKey, "onenet.instance.key");
        String tls = props.getProperty("onenet.tls", "false").trim();
        if (!tls.equals("true") && !tls.equals("false")) {
            throw new IllegalArgumentException("onenet.tls must be true or false");
        }

        var sdkLogger = SdkLogging.create(instanceKey, props.getProperty("onenet.device.key"), props.getProperty("local.token"));
        LOG.info("OneNET SDK 1.0.4 logging initialized");
        LOG.info("Resolving OneNET gateway address");
        String connectionAddress = resolveSdkAddress(host);
        LOG.info("Connecting to OneNET gateway; TLS={}; waiting for instance authentication", Boolean.parseBoolean(tls));
        long startedAt = System.nanoTime();
        new Config(sdkLogger)
                .name("onenet-private-system")
                .connectionHost(connectionAddress)
                .serviceId(serviceId)
                .instanceName(instanceName)
                .instanceKey(instanceKey)
                .enableTls(Boolean.parseBoolean(tls))
                .enableMetrics(false)
                .enableCtrlReconnect(true)
                .ctrlReconnectInterval(30L)
                // 双向设备映射：本地编号 → 云端 Device；云端身份 → 本地编号。
                .deviceConfig(new IDeviceConfig() {
                    /** 本地设备编号映射为云端产品、设备及凭据。 */
                    @Override
                    public Device getDeviceEntity(String originalIdentity) {
                        return localDeviceId.equals(originalIdentity) ? device : null;
                    }

                    /** 反向查找云端设备对应的私有编号。 */
                    @Override
                    public String getOriginalIdentity(String productId, String deviceName) {
                        return device.getProductId().equals(productId)
                                && device.getDeviceName().equals(deviceName) ? localDeviceId : null;
                    }
                })
                .init();
        LOG.info("OneNET SDK instance authenticated in {} ms", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        api = new AdapterApi();
    }

    /** 请求代理设备上线，并在配置的超时时间内等待平台确认。 */
    @Override
    public Result online() throws InterruptedException, ExecutionException, TimeoutException {
        // 等待云端确认，按配置超时；超时交给 HTTP 层转换为 504。
        return result(api.deviceOnline(device).get(timeoutSeconds, TimeUnit.SECONDS).getResponse());
    }

    /** 按配置的物模型标识符转换采样并提交平台。 */
    @Override
    public Result report(Telemetry telemetry) throws InterruptedException, ExecutionException, TimeoutException {
        // 转为物模型属性 OneJSON，标识符必须与产品功能定义完全一致。
        return result(api.uploadProperty(device, new OneJSONRequest(telemetry.oneJsonProperties(mapping)))
                .get(timeoutSeconds, TimeUnit.SECONDS).getResponse());
    }

    /** 请求平台释放该代理设备会话。 */
    @Override
    public Result offline() throws InterruptedException, ExecutionException, TimeoutException {
        return result(api.deviceOffline(device).get(timeoutSeconds, TimeUnit.SECONDS).getResponse());
    }

    /** 按已校验的配置创建云端设备实体。 */
    private static Device configuredDevice(Properties props) {
        String productId = props.getProperty("onenet.product.id", "").trim();
        String deviceName = props.getProperty("onenet.device.name", "").trim();
        String key = props.getProperty("onenet.device.key", "").trim();
        return Device.newBuilder().productId(productId).deviceName(deviceName).key(key).build();
    }

    /** 预检缺项、设备 token 的资源和有效期；凭据真实性最终由 OneNET 鉴权。 */
    static String deviceConfigurationError(Properties props) {
        List<String> errors = new ArrayList<>();
        for (String field : List.of("onenet.product.id", "onenet.device.name", "onenet.device.key")) {
            if (props.getProperty(field, "").isBlank()) errors.add("缺少 " + field);
        }
        if (!errors.isEmpty()) return String.join("；", errors);
        String key = props.getProperty("onenet.device.key").trim();
        try {
            if (key.startsWith("version=")) {
                Map<String, String> token = new HashMap<>();
                for (String part : key.split("&")) {
                    String[] pair = part.split("=", 2);
                    if (pair.length != 2 || token.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8)) != null) {
                        throw new IllegalArgumentException("invalid token fields");
                    }
                }
                String resource = "products/" + props.getProperty("onenet.product.id").trim()
                        + "/devices/" + props.getProperty("onenet.device.name").trim();
                if (!resource.equals(token.get("res"))) errors.add("设备 token 对应的产品或设备与当前配置不一致，请使用新设备的原始 Key 或对应 token");
                if (Long.parseLong(token.getOrDefault("et", "0")) <= Instant.now().getEpochSecond()) errors.add("设备 token 已过期");
                for (String field : List.of("version", "method", "sign")) {
                    if (token.getOrDefault(field, "").isBlank()) errors.add("设备 token 缺少 " + field);
                }
            } else validateKey(key, "onenet.device.key");
        } catch (IllegalArgumentException e) {
            errors.add("onenet.device.key 格式无效，请重新复制完整原始设备 Key");
        }
        return String.join("；", errors);
    }

    /** 检查原始 Base64 Key 的格式；真实性由 OneNET 验证。 */
    private static void validateKey(String key, String field) {
        try {
            if (Base64.getDecoder().decode(key).length == 0) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(field + " must contain the complete Base64 Key from OneNET");
        }
    }

    /** 校验主机端口格式并解析域名，兼容 SDK 只接受 IP 的限制。 */
    private static String resolveSdkAddress(String hostAndPort) {
        URI endpoint = URI.create("tcp://" + hostAndPort);
        if (endpoint.getHost() == null || endpoint.getPort() < 1 || endpoint.getPort() > 65535
                || endpoint.getRawUserInfo() != null || !endpoint.getRawPath().isEmpty()
                || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null) {
            throw new IllegalArgumentException("onenet.host must be host:port");
        }
        try {
            // SDK 1.0.4 只接受 IP，因此先解析官方域名，再保留原端口传给 SDK。
            InetAddress resolved = InetAddress.getByName(endpoint.getHost());
            String ip = resolved.getHostAddress();
            return (resolved instanceof Inet6Address ? "[" + ip + "]" : ip) + ":" + endpoint.getPort();
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Unable to resolve onenet.host: " + endpoint.getHost(), e);
        }
    }

    /** 将 SDK 应答转换为 HTTP 层可读的统一结果。 */
    private Result result(Response response) {
        return new Result(response.getCode(), response.getMsg(), response.getId());
    }

}
