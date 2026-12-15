import { useLocale } from "./locale";
import { Trend } from "./trend";
import React, { useEffect, useState } from "react";
import { api, money, statusNames } from "./api";
import {
  Action,
  Empty,
  Field,
  Header,
  Load,
  Modal,
  useApp,
  useLoad,
} from "./ui";
const labels = {
  pay: "模拟支付",
  cancel: "取消订单",
  reorder: "再来一单",
  remind: "催单",
  accept: "接单",
  reject: "拒单",
  dispatch: "开始派送",
  complete: "完成订单",
};
const confirmations = {
  pay: "Payment recorded",
  cancel: "Order cancelled",
  reorder: "Items added to your cart",
  remind: "Reminder sent",
  accept: "Order accepted",
  reject: "Order rejected",
  dispatch: "Order out for delivery",
  complete: "Order completed",
};
const merchantActions = {
  PAID: ["accept", "reject", "cancel"],
  ACCEPTED: ["dispatch", "cancel"],
  DELIVERING: ["complete"],
};
const studentActions = {
  PROCESSING: ["cancel"],
  PENDING_PAYMENT: ["pay", "cancel"],
  PAID: ["remind", "cancel"],
  ACCEPTED: ["remind"],
  DELIVERING: ["remind"],
  COMPLETED: ["reorder"],
  CANCELLED: ["reorder"],
};
export const demoMode =
  import.meta.env.VITE_DEMO_ACCOUNTS === "true" ||
  (import.meta.env.DEV && import.meta.env.VITE_DEMO_ACCOUNTS !== "false");
export const demoPayment =
  import.meta.env.VITE_DEMO_PAYMENT === "true" ||
  (import.meta.env.VITE_DEMO_PAYMENT !== "false" && demoMode);
function OrderDetail({ id, onClose, goto }) {
  const { t, en, itemName, flavor, time, sets, message } = useLocale();
  const { revision, refresh, user, notify } = useApp();
  const result = useLoad(`/api/orders/${encodeURIComponent(id)}`, revision);
  async function perform(action) {
    let body;
    if (["cancel", "reject"].includes(action)) {
      const reason = window.prompt(
        en
          ? action === "cancel"
            ? "Why are you cancelling this order?"
            : "Why are you rejecting this order?"
          : `请填写${labels[action]}原因`,
        "",
      );
      if (reason === null) return;
      body = { reason: reason.trim() || "用户操作" };
    }
    await api(
      `/api/orders/${encodeURIComponent(id)}/actions/${action}`,
      "POST",
      body,
    );
    refresh();
    notify(({ en }) => (en ? confirmations[action] : `${labels[action]}成功`));
    if (action === "reorder") {
      onClose();
      goto("menu");
    }
  }
  return (
    <Modal title={t("订单详情")} onClose={onClose}>
      <Load result={result}>
        {(o) => (
          <>
            <div className="order-meta">
              <code>{o.id}</code>
              <span className="tag green">
                {t(statusNames[o.status] || o.status)}
              </span>
            </div>
            {(o.lines || []).map((l, i) => (
              <div className="receipt" key={i}>
                <span>
                  {itemName(l.name)}
                  {l.flavor && ` · ${flavor(l.flavor)}`}
                </span>
                <small>×{l.quantity}</small>
                <b>{money(l.priceCents * l.quantity)}</b>
              </div>
            ))}
            <div className="total">
              <span>{t("合计")}</span>
              <strong>{money(o.totalCents)}</strong>
            </div>
            <p>
              {t("打包费")} {money(o.packagingFeeCents)} {t("· 配送费")}{" "}
              {money(o.deliveryFeeCents)}
            </p>
            <p>
              {t("餐具 ·")} {sets(o.utensils)}
              {en ? ", " : "，"}
              {o.deliveryAt
                ? (en ? "Scheduled for " : "预约 ") + time(o.deliveryAt)
                : t("尽快送达")}
            </p>
            {o.address && (
              <p>
                {t("配送至")} {o.address.name} · {o.address.phone} ·{" "}
                {o.address.detail}
              </p>
            )}
            {o.refundStatus === "PENDING" && <p>{t("退款处理中")}</p>}
            {o.refundStatus === "SUCCEEDED" && <p>{t("已退款")}</p>}
            {o.note && (
              <p>
                {t("备注 ·")} {o.note}
              </p>
            )}
            {o.reason && (
              <p>
                {t("取消原因 ·")} {message(o.reason)}
              </p>
            )}
            {o.status === "PENDING_PAYMENT" &&
              user.role === "STUDENT" &&
              !demoPayment && (
                <p>
                  {t(
                    "请在 UniEats 微信小程序使用本账号登录后，打开订单完成支付。",
                  )}
                </p>
              )}
            <div className="actions">
              {(
                (user.role === "MERCHANT" ? merchantActions : studentActions)[
                  o.status
                ] || []
              )
                .filter((a) => a !== "pay" || demoPayment)
                .map((a) => (
                  <Action
                    key={a}
                    onClick={() => perform(a)}
                    className={
                      ["pay", "dispatch", "accept", "complete"].includes(a)
                        ? "primary"
                        : ""
                    }
                  >
                    {t(labels[a])}
                  </Action>
                ))}
            </div>
          </>
        )}
      </Load>
    </Modal>
  );
}
export function Orders({ goto }) {
  const { t, en, time } = useLocale();
  const { revision, refresh, user } = useApp(),
    [page, setPage] = useState(1),
    [status, setStatus] = useState(""),
    [id, setId] = useState(""),
    [search, setSearch] = useState(""),
    [q, setQ] = useState("");
  const params = new URLSearchParams({ page: String(page), size: "12" });
  if (status) params.set("status", status);
  if (q) params.set("keyword", q);
  const result = useLoad("/api/orders?" + params, revision);
  useEffect(() => {
    const timer = setInterval(refresh, 20000);
    return () => clearInterval(timer);
  }, [refresh]);
  return (
    <>
      <Header title={user.role === "MERCHANT" ? t("订单管理") : t("我的订单")}>
        <button onClick={refresh}>{t("刷新")}</button>
      </Header>
      <div className="tools">
        <Field label={t("订单状态")}>
          <select
            value={status}
            onChange={(e) => {
              setStatus(e.target.value);
              setPage(1);
            }}
          >
            <option value="">{t("全部状态")}</option>
            {Object.entries(statusNames).map(([v, n]) => (
              <option key={v} value={v}>
                {t(n)}
              </option>
            ))}
          </select>
        </Field>
        <form
          className="lookup"
          onSubmit={(e) => {
            e.preventDefault();
            setQ(search.trim());
            setPage(1);
          }}
        >
          <Field label={t("订单号")}>
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t("输入订单号")}
            />
          </Field>
          <button>{t("查询")}</button>
        </form>
      </div>
      <Load result={result}>
        {(data) => (
          <>
            {data.items.length ? (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>{t("订单号")}</th>
                      <th>{t("下单时间")}</th>
                      <th>{t("订单状态")}</th>
                      <th>{t("金额")}</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.items.map((o) => (
                      <tr key={o.id}>
                        <td>
                          <code>{o.id}</code>
                        </td>
                        <td>{time(o.createdAt)}</td>
                        <td>
                          <span className="tag">
                            {t(statusNames[o.status] || o.status)}
                          </span>
                        </td>
                        <td>{money(o.totalCents)}</td>
                        <td>
                          <button onClick={() => setId(o.id)}>
                            {t("详情")}
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <Empty>{t("没有符合条件的订单。")}</Empty>
            )}
            <div className="pager">
              <button disabled={page <= 1} onClick={() => setPage(page - 1)}>
                {t("上一页")}
              </button>
              <span>
                {en
                  ? `Page ${page} · ${data.total} ${data.total === 1 ? "order" : "orders"}`
                  : `第 ${page} 页 · 共 ${data.total} 单`}
              </span>
              <button
                disabled={page * 12 >= data.total}
                onClick={() => setPage(page + 1)}
              >
                {t("下一页")}
              </button>
            </div>
          </>
        )}
      </Load>
      {id && <OrderDetail id={id} onClose={() => setId("")} goto={goto} />}
    </>
  );
}
export function Reports() {
  const { t, en, tag, itemName, date } = useLocale();
  const { revision } = useApp();
  const [days, setDays] = useState("1"),
    registrations = useLoad("/api/user/registrations?days=" + days, revision),
    result = useLoad("/api/orders/reports?days=" + days, revision),
    catalog = useLoad("/api/menu/manage/catalog", revision);
  async function download() {
    const blob = await api(
      `/api/orders/reports/export?days=${days}${en ? "&lang=en" : ""}`,
      "GET",
      undefined,
      true,
    );
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = en
      ? `UniEats-sales-${days}d.xlsx`
      : `UniEats-经营报表-${days}天.xlsx`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
  }
  return (
    <>
      <Header title={t("经营工作台")}>
        <select
          aria-label={t("统计周期")}
          value={days}
          onChange={(e) => setDays(e.target.value)}
        >
          <option value="1">{t("今日")}</option>
          <option value="7">{t("近 7 天")}</option>
          <option value="30">{t("近 30 天")}</option>
        </select>
        <Action onClick={download}>{t("导出所选周期 Excel")}</Action>
      </Header>
      <Load result={result}>
        {(r) => (
          <>
            <div className="metrics">
              {[
                [t("营业额"), money(r.summary.revenueCents)],
                [t("订单数"), r.summary.orders],
                [t("有效订单"), r.summary.completed],
                [t("客单价"), money(r.summary.averageCents)],
                [
                  t("订单完成率"),
                  `${(r.summary.completionRate * 100).toFixed(1)}%`,
                ],
                [t("本店首次下单顾客"), r.summary.newCustomers],
              ].map(([label, v]) => (
                <div key={label} className="metric">
                  <small>{label}</small>
                  <strong>{typeof v === "number" ? v.toLocaleString(tag) : v}</strong>
                </div>
              ))}
            </div>

            <div className="report-grid">
              <div className="report-main">
                <section className="panel">
                  {days === "1" ? (
                    <OrderSummary report={r} showRing />
                  ) : (
                    <>
                      <h3>{t("经营趋势")}</h3>
                      <Trend
                        rows={r.days}
                        measures={[
                          {
                            key: "revenueCents",
                            label: t("营业额（元）"),
                            factor: 100,
                          },
                          { key: "orders", label: t("订单数") },
                          { key: "completed", label: t("有效订单数") },
                          { key: "newCustomers", label: t("本店首次下单顾客") },
                        ]}
                      />
                    </>
                  )}
                  <details>
                    <summary>{t("查看每日数据")}</summary>
                    <div className="table-wrap">
                      <table>
                        <thead>
                          <tr>
                            <th>{t("日期")}</th>
                            <th>{t("营业额")}</th>
                            <th>{t("订单")}</th>
                            <th>{t("已完成")}</th>
                            <th>{t("本店首次下单顾客")}</th>
                          </tr>
                        </thead>
                        <tbody>
                          {r.days.map((d) => (
                            <tr key={d.date}>
                              <td>{date(d.date)}</td>
                              <td>{money(d.revenueCents)}</td>
                              <td>{d.orders}</td>
                              <td>{d.completed}</td>
                              <td>{d.newCustomers}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </details>
                </section>
                <div className="report-summaries">
                  {days === "1" ? (
                    <Registrations result={registrations} />
                  ) : (
                    <section className="panel">
                      <OrderSummary report={r} />
                    </section>
                  )}
                  <section className="panel">
                    <h3>{t("商品总览")}</h3>
                    <Load result={catalog}>
                      {(c) => (
                        <>
                          {[
                            ["DISH", en ? "Dishes" : "菜品"],
                            ["COMBO", en ? "Meal deals" : "套餐"],
                          ].map(([type, label]) => {
                            const items = c.items.filter(
                              (item) => item.type === type,
                            );
                            const active = items.filter(
                              (item) => item.onSale,
                            ).length;
                            const inactive = items.length - active;
                            return (
                              <div className="receipt availability" key={type}>
                                <span>{label}</span>
                                <b>
                                  {en
                                    ? `${active} on sale · ${inactive} off sale`
                                    : `起售 ${active} · 停售 ${inactive}`}
                                </b>
                              </div>
                            );
                          })}
                        </>
                      )}
                    </Load>
                  </section>
                </div>
              </div>
              <section className="panel report-ranking">
                <h3>{t("销量 Top 10")}</h3>
                {r.top.length ? (
                  r.top.map((l, i) => (
                    <div
                      key={i}
                      className="receipt rank"
                      style={{
                        "--share": `${(100 * l.quantity) / Math.max(1, r.top[0].quantity)}%`,
                      }}
                    >
                      <span>
                        {i + 1}. {itemName(l.name)}
                      </span>
                      <b>{en ? `${l.quantity} sold` : `${l.quantity} 份`}</b>
                    </div>
                  ))
                ) : (
                  <Empty>{t("暂无已完成订单。")}</Empty>
                )}
              </section>
            </div>
            {days !== "1" && <Registrations result={registrations} />}
          </>
        )}
      </Load>
    </>
  );
}

const statusColors = {
  COMPLETED: "#285c44",
  CANCELLED: "#bd664d",
  DELIVERING: "#87a45d",
  ACCEPTED: "#dbb55c",
  PAID: "#69999a",
  PENDING_PAYMENT: "#9b8cb2",
  PROCESSING: "#8e988d",
};

function OrderSummary({ report, showRing }) {
  const { t, tag } = useLocale();
  const total = report.summary.orders;
  const rows = Object.entries(report.statuses).sort((a, b) => b[1] - a[1]);
  let sum = 0;
  const slices = rows.map(([status, count]) => {
    sum += count;
    return `${statusColors[status]} 0 ${(100 * sum) / Math.max(1, total)}%`;
  });
  return (
    <>
      <h3>{t("订单概况")}</h3>
      <div className={showRing ? "order-distribution" : undefined}>
        {showRing && (
          <div
            className="order-ring"
            aria-hidden="true"
            style={{
              background: total
                ? `conic-gradient(${slices.join(", ")})`
                : "var(--line)",
            }}
          >
            <div>
              <strong>{total.toLocaleString(tag)}</strong>
              <small>{t("订单")}</small>
            </div>
          </div>
        )}
        <div>
          {rows.map(([status, count]) => (
            <div key={status} className="receipt status-count">
              <span>
                <i style={{ background: statusColors[status] }} />
                {t(statusNames[status] || status)}
              </span>
              <b>{count.toLocaleString(tag)}</b>
            </div>
          ))}
        </div>
      </div>
    </>
  );
}

function Registrations({ result }) {
  const { t, date } = useLocale();
  return (
    <section className="panel">
      <h3>{t("平台注册用户")}</h3>
      <Load result={result}>
        {(reg) => (
          <>
            {reg.days.length === 1 && (
              <div className="receipt">
                <span>{t("新增注册")}</span>
                <b>{reg.days[0].newUsers}</b>
              </div>
            )}
            <div className="receipt">
              <span>{t("累计注册")}</span>
              <b>{reg.totalUsers}</b>
            </div>
            {reg.days.length > 1 && (
              <Trend
                rows={reg.days}
                measures={[
                  { key: "newUsers", label: t("新增注册") },
                  { key: "totalUsers", label: t("累计注册") },
                ]}
              />
            )}
            <details>
              <summary>{t("查看每日注册人数")}</summary>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>{t("日期")}</th>
                      <th>{t("新增注册")}</th>
                      <th>{t("累计注册")}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {reg.days.map((d) => (
                      <tr key={d.date}>
                        <td>{date(d.date)}</td>
                        <td>{d.newUsers}</td>
                        <td>{d.totalUsers}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          </>
        )}
      </Load>
    </section>
  );
}
