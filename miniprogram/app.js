const { text } = require("./i18n");
const config = require("./config");
App({
  onLaunch() {
    this.session = wx.getStorageSync("unieats.session") || null;
    this.listeners = new Set();
    this.seenEvents = new Set();
    this.visible = false;
    this.generation = 0;
  },
  onShow() {
    this.visible = true;
    this.connect();
  },
  onHide() {
    this.visible = false;
    this.disconnect();
  },
  authenticated() {
    if (this.session) return true;
    const pages = getCurrentPages();
    if (
      !this.toLogin &&
      pages[pages.length - 1]?.route !== "pages/login/login"
    ) {
      this.toLogin = true;
      wx.navigateTo({
        url: "/pages/login/login",
        complete: () => {
          this.toLogin = false;
        },
      });
    }
    return false;
  },
  setSession(s) {
    this.disconnect();
    this.seenEvents.clear();
    this.session = s;
    if (s) wx.setStorageSync("unieats.session", s);
    else wx.removeStorageSync("unieats.session");
    this.connect();
  },
  request(path, method = "GET", data) {
    return new Promise((resolve, reject) => {
      const token = this.session?.token;
      wx.request({
        url: config.baseUrl + path,
        method,
        data,
        header: token ? { Authorization: "Bearer " + token } : {},
        success: (r) => {
          if (r.statusCode >= 200 && r.statusCode < 300) resolve(r.data);
          else {
            if (
              r.statusCode === 401 &&
              token &&
              this.session?.token === token
            ) {
              this.setSession(null);
              this.authenticated();
            }
            reject(
              Error(
                r.data?.message ||
                  r.data?.detail ||
                  r.data?.error ||
                  `${text().requestFailed} (${r.statusCode})`,
              ),
            );
          }
        },
        fail: () => reject(Error(text().networkError)),
      });
    });
  },
  disconnect() {
    this.generation++;
    clearTimeout(this.retry);
    if (this.socket) {
      this.socket.close();
      this.socket = null;
    }
  },
  async connect() {
    if (!this.session || !this.visible || this.socket || this.connecting)
      return;
    const gen = this.generation;
    this.connecting = true;
    try {
      const { ticket } = await this.request(
        "/api/notifications/ticket",
        "POST",
      );
      if (gen !== this.generation || !this.visible) return;
      const socket = wx.connectSocket({
        url:
          config.baseUrl.replace(/^http/, "ws") +
          "/ws?ticket=" +
          encodeURIComponent(ticket),
        complete: () => {},
      });
      this.socket = socket;
      socket.onMessage((e) => {
        if (this.socket !== socket) return;
        try {
          const v = JSON.parse(e.data);
          if (!v.orderId || !v.eventId || this.seenEvents.has(v.eventId))
            return;
          this.seenEvents.add(v.eventId);
          if (this.seenEvents.size > 256)
            this.seenEvents.delete(this.seenEvents.values().next().value);
          this.listeners.forEach((fn) => fn(v));
        } catch {
          /* Ignore control messages. */
        }
      });
      socket.onClose(() => {
        if (this.socket === socket) {
          this.socket = null;
          this.scheduleConnection();
        }
      });
      socket.onError(() => socket.close());
    } catch {
      this.scheduleConnection();
    } finally {
      this.connecting = false;
      if (gen !== this.generation && this.visible) this.scheduleConnection();
    }
  },
  scheduleConnection() {
    clearTimeout(this.retry);
    if (this.visible && this.session)
      this.retry = setTimeout(() => this.connect(), 5000);
  },
});
