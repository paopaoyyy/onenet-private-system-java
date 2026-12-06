"use strict";

// 页面只调用本机 Java 的 /api/device；云端鉴权和 SDK 操作由后端完成。
const form = document.querySelector("#device-form");
const device = document.querySelector("#device");
const token = document.querySelector("#token");
const temperature = document.querySelector("#temperature");
const humidity = document.querySelector("#humidity");
const sampleTime = document.querySelector("#sample-time");
const statusElement = document.querySelector("#status");
const sampleResult = document.querySelector("#sample-result");
const rawResult = document.querySelector("#raw-result");
const responseText = document.querySelector("#response");
const buttons = form.querySelectorAll("button");
const labels = { online: "设备上线", report: "上报数据", offline: "设备下线" };
const errors = {
  "invalid local token": "请核对本地接入口令。",
  "unknown local device": "请核对私有设备编号。",
  "Device is offline. Send online first.": "设备当前离线，请先上线。"
};
let pending = false;

form.addEventListener("submit", handleSubmit);
for (const button of form.querySelectorAll("[data-action]")) {
  button.addEventListener("click", handleAction);
}

/** 阻止页面跳转，将表单提交转为异步上报请求。 */
function handleSubmit(event) {
  event.preventDefault();
  send("report");
}

/** 从当前按钮读取上线或下线操作，复用同一请求流程。 */
function handleAction(event) {
  send(event.currentTarget.dataset.action);
}

/** 统一切换按钮状态，防止请求尚未结束就重复操作。 */
function setBusy(value) {
  pending = value;
  for (const button of buttons) button.disabled = value;
}

/** 校验输入并提交指定操作；等待期间禁用按钮，结束后恢复。 */
async function send(action) {
  if (pending) return;
  const deviceId = device.value.trim();
  const localToken = token.value.trim();
  if (!device.reportValidity() || !token.reportValidity()) return;
  if (!deviceId || !localToken) {
    showStatus("请填写设备编号和本地接入口令。", "error");
    return;
  }

  const data = { action };
  if (action === "report") {
    if (!temperature.reportValidity() || !humidity.reportValidity() || !sampleTime.reportValidity()) return;
    data.temperature = temperature.valueAsNumber;
    data.humidity = humidity.valueAsNumber;
    if (sampleTime.value) data.sampleTime = Number(sampleTime.value);
  }

  // 禁用按钮，防止用户在同一次请求未完成时重复执行设备操作。
  setBusy(true);
  sampleResult.hidden = true;
  rawResult.hidden = true;
  showStatus("正在请求" + labels[action] + "…", "pending");
  try {
    // 本地口令在请求头发送，不把 OneNET 的实例/设备密钥放入网页。
    const response = await fetch("/api/device", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Device-Id": deviceId,
        "X-Local-Token": localToken
      },
      signal: AbortSignal.timeout(35000),
      body: JSON.stringify(data)
    });
    const result = await response.json();
    responseText.textContent = JSON.stringify(result, null, 2);
    rawResult.hidden = false;
    if (!response.ok || result.code !== 200) {
      showStatus(labels[action] + "失败（HTTP " + response.status + "）。"
        + (errors[result.message] ?? result.message ?? ""), "error");
      return;
    }
    showStatus(labels[action] + "成功 · OneNET", "success");
    if (action === "report") {
      const sample = result.sample;
      sampleResult.textContent = sample.temperature + " ℃ / " + sample.humidity + " % · 采样时间戳 " + sample.sampleTime;
      sampleResult.hidden = false;
    }
  } catch {
    showStatus("未能读取服务响应。请确认 Java 服务仍在运行。", "error");
  } finally {
    setBusy(false);
  }
}

/** 使用 textContent 显示结果，避免把云端返回内容作为 HTML 执行。 */
function showStatus(message, state) {
  statusElement.textContent = message;
  statusElement.dataset.state = state ?? "waiting";
}
