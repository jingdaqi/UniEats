const sessionKey = "unieats.session.v1";
export function readSession() {
  try {
    return JSON.parse(sessionStorage.getItem(sessionKey));
  } catch {
    return null;
  }
}
export function saveSession(value) {
  if (value) sessionStorage.setItem(sessionKey, JSON.stringify(value));
  else sessionStorage.removeItem(sessionKey);
}
export async function api(path, method = "GET", body, binary = false) {
  const headers = {};
  const token = readSession()?.token;
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  let response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new Error("暂时无法连接服务器，请稍后重试。");
  }
  if (!response.ok) {
    const detail = await response.text();
    let error = detail;
    try {
      const json = JSON.parse(detail);
      error = json.message || json.detail || json.error;
    } catch {
      /* plain text response */
    }
    if (response.status === 401 && token && readSession()?.token === token) {
      saveSession(null);
      window.dispatchEvent(new Event("session-expired"));
    }
    throw new Error(
      error && !error.includes("<html")
        ? error
        : `请求失败（${response.status}）`,
    );
  }
  if (binary) return response.blob();
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}
const amount = new Intl.NumberFormat("en-GB", {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
export const money = (cents) => `¥${amount.format(Number(cents || 0) / 100)}`;
export const statusNames = {
  PROCESSING: "处理中",
  PENDING_PAYMENT: "待付款",
  PAID: "待接单",
  ACCEPTED: "待派送",
  DELIVERING: "派送中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
};
export function newId() {
  return (
    globalThis.crypto?.randomUUID?.() ||
    `${Date.now()}-${Math.random().toString(36).slice(2)}`
  );
}
export function checkoutKey(signature) {
  const previous = JSON.parse(
    sessionStorage.getItem("unieats.checkout") || "null",
  );
  if (previous?.signature === signature) return previous.id;
  const id = newId();
  sessionStorage.setItem("unieats.checkout", JSON.stringify({ id, signature }));
  return id;
}
export function clearCheckoutKey() {
  sessionStorage.removeItem("unieats.checkout");
}
export async function uploadImage(file) {
  const form = new FormData();
  form.append("file", file);
  const result = await fetch("/api/user/images", {
    method: "POST",
    headers: { Authorization: `Bearer ${readSession()?.token}` },
    body: form,
  });
  const value = await result.json();
  if (!result.ok) throw Error(value.message || "图片上传失败");
  return value.url;
}
