package io.github.paopaoyyy.onenet;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** 验证真实本机 HTTP 路由和安全边界；云端测试替身只存在于 src/test。 */
class DeviceHttpServerTest {
    private DeviceHttpServer server;
    private final StubAdapter adapter = new StubAdapter();
    private final HttpClient client = HttpClient.newHttpClient();

    /** 使用临时本机端口启动服务，不读取个人配置也不使用实际平台凭据。 */
    @BeforeEach void start() throws Exception {
        Properties p = new Properties();
        p.setProperty("local.device.id", "test-room");
        p.setProperty("local.token", "TEST_ONLY_NOT_A_REAL_SECRET_0001");
        server = new DeviceHttpServer(p, adapter, 0); server.start();
    }

    /** 每个用例结束后回收监听与线程。 */
    @AfterEach void stop() { server.close(); }

    /** 正常提交可获得平台结果和用于页面显示的通用采样数据。 */
    @Test void validRequestReachesAdapter() throws Exception {
        var r = send(request("{\"action\":\"report\",\"temperature\":28.6,\"humidity\":62.3}"));
        assertEquals(200, r.statusCode()); assertEquals(1, adapter.calls.get());
        assertTrue(r.body().contains("\"sample\"")); assertTrue(r.body().contains("private_temp"));
    }

    /** 无效口令必须在 SDK 调用前返回 401。 */
    @Test void invalidTokenDoesNotReachAdapter() throws Exception {
        var r = send(request("{\"action\":\"online\"}").setHeader("X-Local-Token", "wrong"));
        assertEquals(401, r.statusCode()); assertEquals(0, adapter.calls.get());
    }

    /** 未定义字段、重复字段、错误数据类型和格式均不得发送到平台。 */
    @Test void malformedAndUnknownFieldsAreRejected() throws Exception {
        for (String body : new String[]{"null", "[]", "{\"action\":\"online\",\"extra\":1}",
                "{\"action\":\"online\",\"action\":\"offline\"}", "{\"action\":\"report\",\"temperature\":1,\"humidity\":101}"}) {
            assertEquals(400, send(request(body)).statusCode());
        }
        assertEquals(0, adapter.calls.get());
    }

    /** 错误类型和过大请求体在解析之前就被拒绝。 */
    @Test void payloadLimitsAndContentTypeAreEnforced() throws Exception {
        assertEquals(413, send(request(" ".repeat(4097))).statusCode());
        assertEquals(415, send(request("{}").setHeader("Content-Type", "text/plain")).statusCode());
        assertEquals(0, adapter.calls.get());
    }

    /** 跨站请求必须拒绝，且服务不发送 Access-Control-Allow-Origin。 */
    @Test void crossOriginIsRejected() throws Exception {
        var r = send(request("{\"action\":\"online\"}").header("Origin", "https://example.invalid"));
        assertEquals(403, r.statusCode()); assertEquals(0, adapter.calls.get());
        assertTrue(r.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
    }

    /** 被删除的旧健康/调试路由、配置路径和不精确路径均为 404。 */
    @Test void deprecatedAndSecretRoutesAreAbsent() throws Exception {
        for (String path : new String[]{"/health", "/debug", "/config/local.properties", "/api/device/extra", "/.git/config"}) {
            var r = client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(404, r.statusCode(), path);
        }
    }

    /** 首页只引用本地 JS/CSS，并启用禁止行内脚本和嵌入框架的策略。 */
    @Test void staticResourcesHaveSecurityHeaders() throws Exception {
        for (String path : new String[]{"/", "/app.css", "/app.js"}) {
            var r = client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, r.statusCode());
            assertTrue(r.headers().firstValue("Content-Security-Policy").orElseThrow().contains("default-src 'none'"));
            assertEquals("nosniff", r.headers().firstValue("X-Content-Type-Options").orElseThrow());
            assertEquals("no-store", r.headers().firstValue("Cache-Control").orElseThrow());
        }
    }

    /** 一个云端操作等待期间，第二个请求返回 429，避免乱序操作。 */
    @Test void overlappingOperationsAreRejected() throws Exception {
        adapter.block = true;
        var first = client.sendAsync(request("{\"action\":\"online\"}").build(), HttpResponse.BodyHandlers.ofString());
        assertTrue(adapter.entered.await(5, TimeUnit.SECONDS));
        try { assertEquals(429, send(request("{\"action\":\"offline\"}")).statusCode()); }
        finally { adapter.release.countDown(); }
        assertEquals(200, first.get(5, TimeUnit.SECONDS).statusCode());
    }

    /** 构造带本地鉴权头的测试请求。 */
    private HttpRequest.Builder request(String body) {
        return HttpRequest.newBuilder(uri("/api/device")).header("Content-Type", "application/json")
                .header("X-Device-Id", "test-room").header("X-Local-Token", "TEST_ONLY_NOT_A_REAL_SECRET_0001")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

    /** 发送请求并读取 UTF-8 文本响应。 */
    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** 返回当前临时监听地址。 */
    private URI uri(String path) { return URI.create("http://127.0.0.1:" + server.port() + path); }

    /** 测试专用可阻塞适配器，用于验证 HTTP 层不会重复调用；生产包不包含此类。 */
    private static final class StubAdapter implements DeviceAdapter {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        volatile boolean block;
        /** 记录并可阻塞上线请求，模拟尚未完成的云端应答。 */
        @Override public Result online() throws InterruptedException {
            calls.incrementAndGet(); entered.countDown();
            if (block && !release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test timeout");
            return new Result(200, "test accepted", "test-1");
        }
        /** 记录测试上报，不执行任何网络连接。 */
        @Override public Result report(Telemetry value) { calls.incrementAndGet(); return new Result(200, "test accepted", "test-2"); }
        /** 记录测试下线，不改变真实设备状态。 */
        @Override public Result offline() { calls.incrementAndGet(); return new Result(200, "test accepted", "test-3"); }
    }
}
