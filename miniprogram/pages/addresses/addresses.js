const { localizedPage } = require("../../i18n");
const { req, run, confirmAction } = require("../../helpers");
const initial = {
  name: "",
  phone: "",
  detail: "",
  latitude: "",
  longitude: "",
  isDefault: false,
};
localizedPage("addresses", {
  data: { rows: [], edit: null },
  onShow() {
    if (getApp().authenticated()) run(this, () => this.reload());
  },
  async reload() {
    this.setData({ rows: await req("/api/user/addresses") });
  },
  open(e) {
    const idx = e.currentTarget.dataset.index;
    this.setData({
      edit: idx === undefined ? { ...initial } : { ...this.data.rows[idx] },
    });
  },
  close() {
    this.setData({ edit: null });
  },
  field(e) {
    this.setData({ ["edit." + e.currentTarget.dataset.key]: e.detail.value });
  },
  save() {
    run(this, async () => {
      const d = this.data.edit;
      if (
        !d.name?.trim() ||
        !d.phone?.trim() ||
        !d.detail?.trim() ||
        String(d.latitude).trim() === "" ||
        String(d.longitude).trim() === ""
      )
        throw Error("请完整填写收货信息和经纬度。");
      const data = {
        ...d,
        latitude: Number(d.latitude),
        longitude: Number(d.longitude),
      };
      if (
        !Number.isFinite(data.latitude) ||
        !Number.isFinite(data.longitude) ||
        Math.abs(data.latitude) > 90 ||
        Math.abs(data.longitude) > 180
      )
        throw Error("经纬度无效。");
      await req(
        "/api/user/addresses" + (d.id ? "/" + d.id : ""),
        d.id ? "PUT" : "POST",
        data,
      );
      this.close();
      await this.reload();
    });
  },
  remove(e) {
    run(this, async () => {
      if (await confirmAction("删除这个收货地址？")) {
        await req(
          "/api/user/addresses/" + e.currentTarget.dataset.id,
          "DELETE",
        );
        await this.reload();
      }
    });
  },
  exit() {
    run(this, async () => {
      if (await confirmAction("退出当前账号？")) {
        getApp().setSession(null);
        this.setData({ rows: [], edit: null });
        wx.reLaunch({ url: "/pages/login/login" });
      }
    });
  },
});
