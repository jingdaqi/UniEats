const { localizedPage, lineLabels, utensils } = require("../../i18n");
const { req, run, money, show, confirmAction } = require("../../helpers");
localizedPage("cart", {
  data: {
    cart: [],
    addresses: [],
    index: 0,
    note: "",
    total: "0.00",
    utensils: 0,
    deliveryDay: "",
    deliveryTime: "",
  },
  localizedData() {
    return {
      utensilLabels: Array.from({ length: 21 }, (_, i) => utensils(i)),
      cart: this.data.cart.map(lineLabels),
    };
  },
  onShow() {
    if (getApp().authenticated()) run(this, () => this.reload());
  },
  async reload() {
    const [raw, addresses, fees] = await Promise.all([
      req("/api/orders/cart"),
      req("/api/user/addresses"),
      req("/api/orders/fees"),
    ]);
    const oldId = this.data.addresses[this.data.index]?.id;
    let idx = addresses.findIndex((a) => a.id === oldId);
    if (idx < 0)
      idx = Math.max(
        0,
        addresses.findIndex((a) => a.isDefault),
      );
    this.setData({
      cart: raw.map((l) => ({ ...lineLabels(l), price: money(l.priceCents) })),
      addresses,
      labels: addresses.map((a) => a.name + " · " + a.detail),
      index: idx,
      fees,
      pack: money(fees.packagingFeeCents),
      shipping: money(fees.deliveryFeeCents),
      total: money(
        raw.reduce((s, l) => s + l.priceCents * l.quantity, 0) +
          fees.packagingFeeCents +
          fees.deliveryFeeCents,
      ),
    });
  },
  qty(e) {
    run(this, async () => {
      const { index, delta } = e.currentTarget.dataset,
        l = this.data.cart[index];
      await req("/api/orders/cart", "PUT", {
        itemId: l.itemId,
        flavor: l.flavor || "",
        quantity: l.quantity + Number(delta),
      });
      await this.reload();
    });
  },
  clear() {
    run(this, async () => {
      if (await confirmAction("清空购物车中的所有菜品？")) {
        await req("/api/orders/cart", "DELETE");
        await this.reload();
      }
    });
  },
  address(e) {
    this.setData({ index: Number(e.detail.value) });
  },
  addAddress() {
    wx.switchTab({ url: "/pages/addresses/addresses" });
  },
  note(e) {
    this.setData({ note: e.detail.value });
  },
  pref(e) {
    this.setData({ [e.currentTarget.dataset.key]: e.detail.value });
  },
  asap() {
    this.setData({ deliveryDay: "", deliveryTime: "" });
  },
  checkout() {
    run(this, async () => {
      const addr = this.data.addresses[this.data.index];
      if (!addr) throw Error("请先添加配送地址。");
      const { fees, deliveryDay, deliveryTime } = this.data;
      if (Boolean(deliveryDay) !== Boolean(deliveryTime))
        throw Error("预约送达请同时选择日期和时间。");
      const utensils = Number(this.data.utensils),
        deliveryAt = deliveryDay
          ? new Date(deliveryDay + "T" + deliveryTime + ":00").toISOString()
          : null;
      const sig = JSON.stringify([
        getApp().session.user.id,
        addr.id,
        this.data.note,
        utensils,
        deliveryAt,
        fees.packagingFeeCents,
        fees.deliveryFeeCents,
        this.data.cart.map((l) => [
          l.itemId,
          l.flavor,
          l.quantity,
          l.priceCents,
        ]),
      ]);
      let c = wx.getStorageSync("unieats.checkout");
      if (c?.sig !== sig) {
        c = {
          sig,
          id: `wx-${Date.now()}-${Math.random().toString(36).slice(2)}`,
        };
        wx.setStorageSync("unieats.checkout", c);
      }
      const order = await req("/api/orders/checkout", "POST", {
        addressId: addr.id,
        note: this.data.note,
        requestId: c.id,
        utensils,
        deliveryAt,
        expectedPackagingFeeCents: fees.packagingFeeCents,
        expectedDeliveryFeeCents: fees.deliveryFeeCents,
      });
      wx.removeStorageSync("unieats.checkout");
      this.setData({ note: "" });
      if (order.status === "CANCELLED")
        show(order.reason || "库存不足，订单已取消");
      wx.switchTab({ url: "/pages/orders/orders" });
    });
  },
});
