const { localizedPage } = require("../../i18n");
const config = require("../../config");
const { req, run } = require("../../helpers");
const wxCode = () =>
  new Promise((resolve, reject) =>
    wx.login({
      success: (r) => resolve(r.code),
      fail: (e) => reject(Error(e.errMsg || "微信登录失败")),
    }),
  );
localizedPage("login", {
  data: { demo: config.demo, account: false, username: "", password: "" },
  toggle() {
    this.setData({ account: !this.data.account, error: "" });
  },
  field(e) {
    this.setData({ [e.currentTarget.dataset.key]: e.detail.value });
  },
  login() {
    run(this, async () =>
      this.enter(
        await req("/api/auth/wechat", "POST", { code: await wxCode() }),
      ),
    );
  },
  accountLogin() {
    run(this, async () => {
      const { username, password } = this.data;
      if (!username || !password) throw Error("请输入账号和密码。");
      const s = await req("/api/auth/login", "POST", { username, password });
      if (s.user.role !== "STUDENT") throw Error("小程序仅支持学生账号。");
      getApp().setSession(s);
      try {
        if (!config.demo)
          await req("/api/user/wechat-bind", "POST", { code: await wxCode() });
      } catch (e) {
        getApp().setSession(null);
        throw e;
      }
      this.setData({ password: "" });
      this.enter(s);
    });
  },
  demo() {
    if (config.demo)
      run(this, async () =>
        this.enter(
          await req("/api/auth/login", "POST", {
            username: "student",
            password: "UniEats123!",
          }),
        ),
      );
  },
  enter(s) {
    if (getApp().session?.token !== s.token) getApp().setSession(s);
    wx.switchTab({ url: "/pages/home/home" });
  },
});
