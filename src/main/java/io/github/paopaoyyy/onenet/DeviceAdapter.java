package io.github.paopaoyyy.onenet;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/** 接入层约定：HTTP 层只关心这三个操作，SDK 细节放在具体适配器中。 */
public interface DeviceAdapter {
    /** 代理设备上线，返回平台业务应答。 */
    Result online() throws InterruptedException, ExecutionException, TimeoutException;
    /** 上报一次采样；实现类负责转成目标平台格式。 */
    Result report(Telemetry telemetry) throws InterruptedException, ExecutionException, TimeoutException;
    /** 代理设备下线，结束当前设备会话。 */
    Result offline() throws InterruptedException, ExecutionException, TimeoutException;

    /** SDK 业务应答；200 才表示成功，messageId 可用于关联某次请求。 */
    record Result(int code, String message, String messageId) {
        /** 平台业务码 200 才表示操作成功。 */
        public boolean succeeded() {
            return code == 200;
        }
    }
}
