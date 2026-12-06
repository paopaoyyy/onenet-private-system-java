package io.github.paopaoyyy.onenet;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;

/** 本机 HTTP 边界：静态页面与唯一设备接口；不提供调试、配置和密钥导出接口。 */
final class DeviceHttpServer implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(DeviceHttpServer.class);
    private static final Gson JSON = new Gson();
    private static final int MAX_BODY_BYTES = 4096;
    private static final Map<String, String> ASSETS = Map.of("/", "text/html; charset=utf-8",
            "/app.css", "text/css; charset=utf-8", "/app.js", "text/javascript; charset=utf-8");
    private final HttpServer server;
    private final ThreadPoolExecutor executor;
    private final DeviceAdapter adapter;
    private final String localDeviceId;
    private final byte[] localToken;
    private final PropertyMapping mapping;
    private final Semaphore operation = new Semaphore(1);

    /** 创建本机服务器；端口 0 仅用于测试挑选临时端口，不在用户配置中开放。 */
    DeviceHttpServer(Properties properties, DeviceAdapter adapter, int port) throws IOException {
        this.adapter = adapter;
        localDeviceId = AppConfig.required(properties, "local.device.id");
        localToken = AppConfig.required(properties, "local.token").getBytes(StandardCharsets.UTF_8);
        mapping = PropertyMapping.from(properties);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 32);
        executor = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32),
                new ThreadPoolExecutor.AbortPolicy());
        server.setExecutor(executor);
        server.createContext("/", this::handle);
    }

    /** 开始监听；应用入口应提前完成云端实例初始化。 */
    void start() { server.start(); }

    /** 返回实际监听端口，供随机端口的自动测试使用。 */
    int port() { return server.getAddress().getPort(); }

    /** 停止监听并回收线程，供测试清理和应用退出使用。 */
    @Override
    public void close() { server.stop(0); executor.shutdownNow(); }

    /** 设置安全响应头、校验来源，只按精确路径白名单分发资源和接口。 */
    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("X-Frame-Options", "DENY");
            headers.set("Referrer-Policy", "no-referrer");
            headers.set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; "
                    + "connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
            if (!trustedSource(exchange)) {
                sendJson(exchange, 403, response("untrusted request source"));
                return;
            }
            String path = exchange.getRequestURI().getRawPath();
            if (ASSETS.containsKey(path)) serveAsset(exchange, path);
            else if ("/api/device".equals(path)) handleDevice(exchange);
            else sendJson(exchange, 404, response("not found"));
        }
    }

    /** 限制 Host 防止 DNS 重绑定；浏览器携带 Origin 时只允许当前本地来源。 */
    private boolean trustedSource(HttpExchange exchange) {
        Set<String> hosts = Set.of("127.0.0.1:" + port(), "localhost:" + port());
        String host = exchange.getRequestHeaders().getFirst("Host");
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        return host != null && hosts.contains(host) && (origin == null || origin.equals("http://" + host));
    }

    /** 只读取固定 classpath 资源，不把请求路径拼接成磁盘文件路径。 */
    private void serveAsset(HttpExchange exchange, String path) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", "GET");
            sendJson(exchange, 405, response("use GET"));
            return;
        }
        String name = "/".equals(path) ? "/index.html" : path;
        try (var input = DeviceHttpServer.class.getResourceAsStream(name)) {
            if (input == null) { sendJson(exchange, 500, response("missing application resource")); return; }
            byte[] content = input.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", ASSETS.get(path));
            exchange.sendResponseHeaders(200, content.length);
            exchange.getResponseBody().write(content);
        }
    }

    /** 校验口令、编号、请求体后执行 SDK 操作；失败请求不会转发到平台。 */
    private void handleDevice(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", "POST");
            sendJson(exchange, 405, response("use POST")); return;
        }
        String token = exchange.getRequestHeaders().getFirst("X-Local-Token");
        if (token == null || !MessageDigest.isEqual(localToken, token.getBytes(StandardCharsets.UTF_8))) {
            sendJson(exchange, 401, response("invalid local token")); return;
        }
        if (!localDeviceId.equals(exchange.getRequestHeaders().getFirst("X-Device-Id"))) {
            sendJson(exchange, 404, response("unknown local device")); return;
        }
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !"application/json".equals(contentType.split(";", 2)[0].trim())) {
            sendJson(exchange, 415, response("use Content-Type: application/json")); return;
        }
        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            sendJson(exchange, 413, response("request body exceeds 4096 bytes")); return;
        }
        DeviceCommand command;
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            command = DeviceCommand.parse(text, Clock.systemUTC());
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException | IOException e) {
            // 固定提示不回显请求片段，防止解析错误把口令或攻击内容带回页面。
            sendJson(exchange, 400, response("Invalid request: check action, fields, ranges and sampleTime")); return;
        }
        if (!operation.tryAcquire()) {
            sendJson(exchange, 429, response("another device operation is in progress")); return;
        }
        try {
            DeviceAdapter.Result result = switch (command.action()) {
                case "online" -> adapter.online();
                case "report" -> adapter.report(command.telemetry());
                case "offline" -> adapter.offline();
                default -> throw new IllegalStateException("unreachable action");
            };
            JsonObject reply = response(result.message());
            reply.addProperty("action", command.action());
            reply.addProperty("code", result.code());
            reply.addProperty("messageId", result.messageId());
            if (command.telemetry() != null) {
                reply.add("properties", command.telemetry().oneJsonProperties(mapping));
                reply.add("sample", JSON.toJsonTree(command.telemetry()));
            }
            int status = result.succeeded() ? 200 : 502;
            LOG.info("Device operation completed: code={}, HTTP={}", result.code(), status);
            sendJson(exchange, status, reply);
        } catch (TimeoutException e) {
            sendJson(exchange, 504, response("OneNET SDK response timed out"));
        } catch (InterruptedException | ExecutionException | RuntimeException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            LOG.warn("Device operation failed: {}", e.getClass().getSimpleName());
            sendJson(exchange, 502, response("OneNET SDK operation failed"));
        } finally { operation.release(); }
    }

    /** 创建不含账号、配置和密钥的基础响应。 */
    private static JsonObject response(String message) {
        JsonObject response = new JsonObject();
        response.addProperty("mode", "onenet"); response.addProperty("message", message);
        return response;
    }

    /** 按 UTF-8 字节长度输出 JSON，供所有错误和业务响应共用。 */
    private static void sendJson(HttpExchange exchange, int status, JsonObject body) throws IOException {
        byte[] bytes = JSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
