const {
  localizedPage,
  text,
  lineLabels,
  utensils,
  message,
} = require("../../i18n");
const { req, run, money, show, confirmAction } = require("../../helpers");
const config = require("../../config");
const actions = {
  PROCESSING: ["cancel"],
  PENDING_PAYMENT: ["pay", "cancel"],
  PAID: ["remind", "cancel"],
  ACCEPTED: ["remind"],
  DELIVERING: ["remind"],
  COMPLETED: ["reorder"],
  CANCELLED: ["reorder"],
};
const format = (o) => ({
  ...o,
  label: text()[o.status] || o.status,
  amount: money(o.totalCents),
  pack: money(o.packagingFeeCents),
  shipping: money(o.deliveryFeeCents),
  cutlery: utensils(o.utensils),
  displayReason: message(o.reason) || "",
  delivery: o.deliveryAt
    ? new Date(o.deliveryAt).toLocaleString(text().dateLocale)
    : text().asap,
  date: String(o.createdAt || "")
    .replace("T", " ")
    .slice(0, 19),
  lines: (o.lines || []).map((l) => ({
    ...lineLabels(l),
    amount: money(l.priceCents * l.quantity),
  })),
  actions: (actions[o.status] || []).map((key) => ({
    key,
    label: text()[key],
  })),
});
localizedPage("orders", {
  data: { rows: [], total: 0, page: 1, detail: null },
  localizedData() {
    return {
      rows: this.data.rows.map(format),
      detail: this.data.detail ? format(this.data.detail) : null,
    };
  },
  onShow() {
    this.alive = true;
    if (!getApp().authenticated()) return;
    run(this, () => this.reload());
    this.notice = () => {
      if (!this.busy) run(this, () => this.reload());
    };
    getApp().listeners.add(this.notice);
    this.timer = setInterval(this.notice, 20000);
  },
  onHide() {
    this.alive = false;
    getApp().listeners.delete(this.notice);
    clearInterval(this.timer);
  },
  onUnload() {
    this.onHide();
  },
  async reload() {
    const data = await req("/api/orders?page=" + this.data.page + "&size=10");
    this.setData({ rows: data.items.map(format), total: data.total });
    if (this.data.detail) await this.openId(this.data.detail.id);
  },
  async openId(id) {
    this.setData({
      detail: format(await req("/api/orders/" + encodeURIComponent(id))),
    });
  },
  open(e) {
    run(this, () => this.openId(e.currentTarget.dataset.id));
  },
  close() {
    this.setData({ detail: null });
  },
  page(e) {
    run(this, async () => {
      this.setData({
        page: this.data.page + Number(e.currentTarget.dataset.delta),
        detail: null,
      });
      await this.reload();
    });
  },
  action(e) {
    run(this, async () => {
      const key = e.currentTarget.dataset.key,
        id = this.data.detail.id;
      if (key === "cancel" && !(await confirmAction("确定取消这个订单？")))
        return;
      if (key === "pay" && !config.demo) {
        const data = await req(`/api/orders/${id}/wechat-pay`, "POST");
        await new Promise((resolve, reject) =>
          wx.requestPayment({
            ...data,
            success: resolve,
            fail: (e) => reject(Error(e.errMsg || "支付尚未完成")),
          }),
        );
      } else {
        await req(
          `/api/orders/${id}/actions/${key}`,
          "POST",
          key === "cancel" ? { reason: "顾客取消" } : undefined,
        );
      }
      if (key === "reorder") {
        this.close();
        wx.switchTab({ url: "/pages/cart/cart" });
      } else {
        show(text()[key + "Sent"]);
        await this.reload();
      }
    });
  },
});
