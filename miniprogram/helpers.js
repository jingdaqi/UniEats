const config = require("./config");
const money = (n) => (Number(n || 0) / 100).toFixed(2);
const { text, message, errorText } = require("./i18n");
const req = (...args) => getApp().request(...args);
async function run(page, fn) {
  if (page.busy) return;
  page.busy = true;
  page.setData({ loading: true, error: "" });
  try {
    await fn();
  } catch (e) {
    if (page.alive !== false) {
      page.lastError = e.message;
      page.setData({ error: errorText(e.message) });
    }
  } finally {
    page.busy = false;
    if (page.alive !== false) page.setData({ loading: false });
  }
}
const itemPhoto = (url) =>
  url?.startsWith("/") ? config.baseUrl + url : url || "";
const confirmAction = (content) =>
  new Promise((resolve) =>
    wx.showModal({
      title: text().confirmTitle,
      confirmText: text().confirm,
      cancelText: text().dismiss,
      content: message(content),
      success: (r) => resolve(r.confirm),
      fail: () => resolve(false),
    }),
  );
function show(e) {
  wx.showToast({ title: message(e), icon: "none" });
}
module.exports = { money, req, run, itemPhoto, confirmAction, show };
