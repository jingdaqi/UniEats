import {
  useLocale,
  LocaleProvider,
  LanguageSwitch,
  ToastMessage,
} from "./locale";
import { chime } from "./sound";
import React, { useCallback, useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  api,
  clearCheckoutKey,
  readSession,
  saveSession,
  statusNames,
} from "./api";
import {
  AppContext,
  Empty,
  Field,
  Header,
  Load,
  useLoad,
  watchOrders,
} from "./ui";
import { Addresses, StudentMenu } from "./student";
import { ManageMenu, Employees } from "./merchant";
import { demoMode, Orders, Reports } from "./orders";
import "./style.css";

function Brand() {
  return (
    <span className="brand">
      <i aria-hidden="true">U</i>UniEats
    </span>
  );
}
function Login({ onLogin, initialError }) {
  const { t, message } = useLocale();
  const [register, setRegister] = useState(false),
    [username, setUsername] = useState(""),
    [password, setPassword] = useState(""),
    [name, setName] = useState(""),
    [error, setError] = useState(initialError),
    [busy, setBusy] = useState(false);
  async function submit(e) {
    e.preventDefault();
    setError("");
    setBusy(true);
    try {
      const session = await api(
        "/api/auth/" + (register ? "register" : "login"),
        "POST",
        register ? { username, password, name } : { username, password },
      );
      saveSession(session);
      onLogin(session);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <main className="login">
      <section className="login-photo">
        <Brand />
        <h1>{t("校园点餐")}</h1>
      </section>
      <section className="login-form">
        <LanguageSwitch />
        <div>
          <Brand />
          <h2>{register ? t("注册学生账号") : t("登录 UniEats")}</h2>
          <p>
            {register
              ? t("创建账号，选择校园档口开始点餐。")
              : t("学生和档口员工均可使用账号登录。")}
          </p>
          <form onSubmit={submit}>
            <fieldset disabled={busy}>
              <Field label={t("账号")}>
                <input
                  required
                  name="username"
                  autoComplete="username"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                />
              </Field>
              {register && (
                <Field label={t("姓名")}>
                  <input
                    required
                    name="name"
                    autoComplete="name"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                  />
                </Field>
              )}
              <Field label={t("密码")}>
                <input
                  required
                  type="password"
                  name="password"
                  minLength={register ? 8 : 1}
                  autoComplete={register ? "new-password" : "current-password"}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </Field>
              {error && (
                <p className="notice" role="alert">
                  {message(error)}
                </p>
              )}
              <button className="primary wide">
                {busy ? t("请稍候…") : register ? t("注册并登录") : t("登录")}
              </button>
            </fieldset>
          </form>
          <button
            className="link"
            onClick={() => {
              setRegister(!register);
              setError("");
            }}
          >
            {register ? t("已有账号，返回登录") : t("注册学生账号")}
          </button>
          {demoMode && !register && (
            <div className="demo">
              <span>{t("演示账号")}</span>
              {[
                ["student", t("学生")],
                ["merchant", t("档口一")],
                ["merchant2", t("档口二")],
              ].map(([v, n]) => (
                <button
                  key={v}
                  onClick={() => {
                    setUsername(v);
                    setPassword("UniEats123!");
                  }}
                >
                  {n}
                </button>
              ))}
            </div>
          )}
        </div>
      </section>
    </main>
  );
}
const demoNames = new Map([
  ["student", "Lin"],
  ["merchant", "Stall 1 owner"],
  ["merchant2", "Stall 2 owner"],
]);
const studentPages = [
  ["menu", "校园点餐"],
  ["orders", "我的订单"],
  ["addresses", "收货地址"],
  ["notices", "消息"],
];
const merchantPages = [
  ["reports", "工作台"],
  ["orders", "订单管理"],
  ["manage", "档口菜单"],
  ["employees", "员工管理"],
  ["notices", "消息"],
];
function Notices({ revision }) {
  const { t } = useLocale();
  const result = useLoad("/api/notifications/inbox", revision);
  return (
    <>
      <Header title={t("订单消息")} />
      <Load result={result}>
        {(data) => {
          const rows = Array.isArray(data) ? data : data.items || [];
          return (
            <div className="panel">
              {rows.map((n, i) => (
                <div className="receipt" key={n.eventId || i}>
                  <span>{t(eventLabel(n))}</span>
                  <code>{n.orderId}</code>
                </div>
              ))}
              {!rows.length && <Empty>{t("暂时没有订单消息。")}</Empty>}
            </div>
          );
        }}
      </Load>
    </>
  );
}
function eventLabel(n) {
  if (n.kind === "REMINDER" || n.kind === "REMIND") return "顾客催单";
  return statusNames[n.status] || "订单更新";
}
function Home({ session, onLogout }) {
  const { t, en } = useLocale();
  const { user } = session,
    nav = user.role === "MERCHANT" ? merchantPages : studentPages;
  const fromHash = () => {
    const key = location.hash.slice(1);
    return nav.some(([k]) => k === key) ? key : nav[0][0];
  };
  const [page, setPage] = useState(fromHash),
    [revision, setRevision] = useState(0),
    [busy, setBusy] = useState(false),
    [toast, setToast] = useState(null),
    [connected, setConnected] = useState(false);
  const audio = useRef(null);
  const [sound, setSound] = useState(false);
  const seenEvents = useRef(new Set());
  const lock = useRef(false),
    timeout = useRef(null);
  const refresh = useCallback(() => setRevision((v) => v + 1), []);
  const notify = useCallback((message, error = false) => {
    clearTimeout(timeout.current);
    setToast({ message, error });
    timeout.current = setTimeout(() => setToast(null), error ? 12000 : 4500);
  }, []);
  async function act(operation) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    try {
      await operation();
    } catch (e) {
      notify(e.message || "操作失败", true);
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  const goto = (key) => {
    location.hash = key;
    setPage(key);
  };
  useEffect(() => {
    const fn = () => setPage(fromHash());
    window.addEventListener("hashchange", fn);
    return () => window.removeEventListener("hashchange", fn);
  }, [user.role]);
  useEffect(
    () =>
      watchOrders((n) => {
        if (!n.orderId || seenEvents.current.has(n.eventId)) return;
        seenEvents.current.add(n.eventId);
        if (seenEvents.current.size > 128)
          seenEvents.current.delete(seenEvents.current.values().next().value);
        if (
          user.role === "MERCHANT" &&
          n.toMerchant &&
          ["NEW_ORDER", "REMINDER"].includes(n.kind)
        )
          chime(audio.current, n.kind === "REMINDER");
        notify(
          ({ en, t }) =>
            `${en ? "Order" : "订单"} ${n.orderId} · ${t(eventLabel(n))}`,
        );
        refresh();
      }, setConnected),
    [session.token, refresh, notify],
  );
  useEffect(
    () => () => {
      clearTimeout(timeout.current);
      if (audio.current) audio.current.close().catch(() => {});
    },
    [],
  );
  async function toggleSound() {
    if (audio.current) {
      const old = audio.current;
      audio.current = null;
      setSound(false);
      await old.close();
      return;
    }
    const Engine = window.AudioContext || window.webkitAudioContext;
    if (!Engine) {
      notify("浏览器不支持声音提醒", true);
      return;
    }
    const context = new Engine();
    try {
      await context.resume();
      audio.current = context;
      setSound(true);
      chime(context, false);
    } catch {
      await context.close();
      notify("请允许浏览器播放声音后重试", true);
    }
  }
  return (
    <AppContext.Provider
      value={{ user, revision, refresh, busy, act, notify, toast }}
    >
      <header className="site-header">
        <Brand />
        <span className="role">
          {user.role === "MERCHANT" ? t("商家中心") : t("学生点餐")}
        </span>
        <div className="user">
          <LanguageSwitch />
          {user.role === "MERCHANT" && (
            <button
              className="notices-audio"
              aria-pressed={sound}
              onClick={toggleSound}
            >
              {sound ? t("关闭响铃") : t("开启来单响铃")}
            </button>
          )}
          <span>
            {en && demoMode
              ? demoNames.get(user.username) || user.name
              : user.name}
          </span>
          <button className="quiet" onClick={onLogout}>
            {t("退出")}
          </button>
        </div>
      </header>
      <div className="shell">
        <aside className="sidebar">
          <nav aria-label={t("主导航")}>
            {nav.map(([key, label]) => (
              <button
                key={key}
                className={page === key ? "current" : ""}
                aria-current={page === key ? "page" : undefined}
                onClick={() => goto(key)}
              >
                {t(label)}
              </button>
            ))}
          </nav>
          <small className="connected">
            <i className={connected ? "online" : ""} />
            {connected ? t("实时通知已连接") : t("实时通知重连中")}
          </small>
        </aside>
        <main className="workspace" key={page}>
          {page === "menu" ? (
            <StudentMenu goto={goto} />
          ) : page === "orders" ? (
            <Orders goto={goto} />
          ) : page === "addresses" ? (
            <Addresses />
          ) : page === "manage" ? (
            <ManageMenu />
          ) : page === "reports" ? (
            <Reports />
          ) : page === "notices" ? (
            <Notices revision={revision} />
          ) : (
            <Employees />
          )}
        </main>
      </div>
      {toast && (
        <div
          className={"toast " + (toast.error ? "bad" : "")}
          role={toast.error ? "alert" : "status"}
        >
          <ToastMessage message={toast.message} />
          <button aria-label={t("关闭提示")} onClick={() => setToast(null)}>
            ×
          </button>
        </div>
      )}
    </AppContext.Provider>
  );
}
function App() {
  const [session, setSession] = useState(readSession),
    [error, setError] = useState("");
  useEffect(() => {
    const fn = () => {
      setSession(null);
      setError("登录已过期，请重新登录。");
    };
    window.addEventListener("session-expired", fn);
    return () => window.removeEventListener("session-expired", fn);
  }, []);
  return session?.user ? (
    <Home
      key={session.user.id}
      session={session}
      onLogout={() => {
        saveSession(null);
        clearCheckoutKey();
        setError("");
        location.hash = "";
        setSession(null);
      }}
    />
  ) : (
    <Login onLogin={setSession} initialError={error} />
  );
}
createRoot(document.getElementById("root")).render(
  <LocaleProvider>
    <App />
  </LocaleProvider>,
);
