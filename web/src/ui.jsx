import { useLocale, ToastMessage } from "./locale";
import React, { useContext, useEffect, useRef, useState } from "react";
import { api } from "./api";
export const AppContext = React.createContext(null);
export const useApp = () => useContext(AppContext);
export function useLoad(path, revision) {
  const [result, setResult] = useState({});
  useEffect(() => {
    let alive = true;
    if (path)
      api(path)
        .then((data) => {
          if (alive) setResult({ path, data });
        })
        .catch((e) => {
          if (alive) setResult({ path, error: e.message });
        });
    return () => {
      alive = false;
    };
  }, [path, revision]);
  return result.path === path && path ? result : {};
}
export function Load({ result, children }) {
  const { t, message } = useLocale();
  if (result.error)
    return (
      <p className="notice" role="alert">
        {message(result.error)}
      </p>
    );
  if (result.data === undefined)
    return (
      <p className="empty" role="status">
        {t("正在加载…")}
      </p>
    );
  return children(result.data);
}
export function Field({ label, children }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
    </label>
  );
}
export function Header({ title, children }) {
  return (
    <div className="section-head">
      <h2>{title}</h2>
      <div className="actions">{children}</div>
    </div>
  );
}
export function Empty({ children }) {
  return <p className="empty">{children}</p>;
}
export function Modal({ title, onClose, children }) {
  const { t } = useLocale();
  const ref = useRef(null);
  const { toast } = useApp();
  useEffect(() => {
    const dialog = ref.current;
    dialog.showModal();
    return () => dialog.close();
  }, []);
  return (
    <dialog
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
    >
      <div className="section-head">
        <h2>{title}</h2>
        <button className="quiet" aria-label={t("关闭")} onClick={onClose}>
          {t("关闭")}
        </button>
      </div>
      {toast?.error && (
        <p className="notice" role="alert">
          <ToastMessage message={toast.message} />
        </p>
      )}
      {children}
    </dialog>
  );
}
export function InlineForm({ onSubmit, children, ...rest }) {
  const { act, busy } = useApp();
  return (
    <form
      {...rest}
      onSubmit={(e) => {
        e.preventDefault();
        const form = e.currentTarget;
        act(() => onSubmit(Object.fromEntries(new FormData(form)), form));
      }}
    >
      <fieldset disabled={busy}>{children}</fieldset>
    </form>
  );
}
export function Action({ onClick, children, ...props }) {
  const { act, busy } = useApp();
  return (
    <button
      type="button"
      {...props}
      disabled={busy || props.disabled}
      onClick={() => act(onClick)}
    >
      {children}
    </button>
  );
}
export function watchOrders(onEvent, onConnection) {
  let stopped = false,
    socket,
    timer,
    delay = 800;
  const reconnect = () => {
    if (stopped) return;
    onConnection(false);
    timer = setTimeout(connect, delay);
    delay = Math.min(delay * 2, 20000);
  };
  async function connect() {
    try {
      const { ticket } = await api("/api/notifications/ticket", "POST");
      if (stopped) return;
      const url = new URL("/ws", location.href);
      url.protocol = location.protocol === "https:" ? "wss:" : "ws:";
      url.searchParams.set("ticket", ticket);
      socket = new WebSocket(url);
      socket.onopen = () => {
        delay = 800;
        onConnection(true);
      };
      socket.onmessage = (e) => {
        try {
          onEvent(JSON.parse(e.data));
        } catch {
          /* Ignore control messages. */
        }
      };
      socket.onclose = reconnect;
      socket.onerror = () => socket.close();
    } catch {
      reconnect();
    }
  }
  connect();
  return () => {
    stopped = true;
    clearTimeout(timer);
    if (socket) socket.close();
  };
}
