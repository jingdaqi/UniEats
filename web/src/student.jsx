import { useLocale } from "./locale";
import React, { useState } from "react";
import { api, checkoutKey, clearCheckoutKey, money } from "./api";
import {
  Action,
  Empty,
  Field,
  Header,
  InlineForm,
  Load,
  Modal,
  useApp,
  useLoad,
} from "./ui";

function Dish({ item, items, closed }) {
  const { t, itemName, en } = useLocale();
  const { refresh, notify } = useApp();
  const [values, setValues] = useState({});
  const flavors = item.flavors || [];
  const flavor = flavors
    .map((group, i) => values[i] || group.options[0])
    .join(" / ");
  async function add() {
    const cart = await api("/api/orders/cart");
    const old = cart.find(
      (x) => x.itemId === item.id && (x.flavor || "") === flavor,
    );
    await api("/api/orders/cart", "PUT", {
      itemId: item.id,
      quantity: (old?.quantity || 0) + 1,
      flavor,
    });
    refresh();
    notify(({ en, itemName }) =>
      en
        ? `Added ${itemName(item.name)} to your cart`
        : `${itemName(item.name)} 已加入购物车`,
    );
  }
  return (
    <article className="dish">
      {item.imageUrl && (
        <img
          className="dish-photo"
          src={item.imageUrl}
          alt=""
          onError={(e) => (e.target.hidden = true)}
        />
      )}
      <div className="dish-content">
        <div className="item-top">
          <h3>{itemName(item.name)}</h3>
          {item.type === "COMBO" && <small className="tag">{t("套餐")}</small>}
        </div>
        {item.description && <p>{itemName(item.description)}</p>}
        {item.components?.length > 0 && (
          <p>
            {t("内含")}{" "}
            {item.components
              .map(
                (p) =>
                  (itemName(items.find((i) => i.id === p.itemId)?.name) ||
                    t("菜品") + " " + p.itemId) +
                  " ×" +
                  p.quantity,
              )
              .join(en ? ", " : "、")}
          </p>
        )}
        {flavors.map((group, i) => (
          <label className="flavor" key={group.name}>
            {itemName(group.name)}
            <select
              value={values[i] || group.options[0]}
              onChange={(e) => setValues({ ...values, [i]: e.target.value })}
            >
              {group.options.map((o) => (
                <option key={o} value={o}>
                  {itemName(o)}
                </option>
              ))}
            </select>
          </label>
        ))}
        <div className="item-foot">
          <strong>{money(item.priceCents)}</strong>
          <Action
            disabled={closed || !item.onSale || item.stock < 1}
            onClick={add}
          >
            {closed ? t("已打烊") : item.stock < 1 ? t("已售罄") : t("＋ 加入")}
          </Action>
        </div>
      </div>
    </article>
  );
}
function Cart({ cart, addresses, fees, onOrders, onAddresses }) {
  const { t, itemName, flavor, sets, en } = useLocale();
  const { refresh, user, notify } = useApp();
  const [address, setAddress] = useState(""),
    [note, setNote] = useState(""),
    [utensils, setUtensils] = useState(0),
    [delivery, setDelivery] = useState("");
  const addressId =
    address ||
    String((addresses.find((a) => a.isDefault) || addresses[0])?.id || "");
  const subtotal = cart.reduce(
    (sum, line) => sum + line.priceCents * line.quantity,
    0,
  );
  const total = subtotal + fees.packagingFeeCents + fees.deliveryFeeCents;
  async function change(line, quantity) {
    await api("/api/orders/cart", "PUT", {
      itemId: line.itemId,
      quantity,
      flavor: line.flavor || "",
    });
    refresh();
  }
  async function checkout() {
    const signature = JSON.stringify([
      user.id,
      addressId,
      note,
      utensils,
      delivery,
      fees.packagingFeeCents,
      fees.deliveryFeeCents,
      cart.map((l) => [l.itemId, l.flavor, l.quantity, l.priceCents]),
    ]);
    const order = await api("/api/orders/checkout", "POST", {
      addressId: Number(addressId),
      requestId: checkoutKey(signature),
      note,
      utensils,
      deliveryAt: delivery ? new Date(delivery).toISOString() : null,
      expectedPackagingFeeCents: fees.packagingFeeCents,
      expectedDeliveryFeeCents: fees.deliveryFeeCents,
    });
    clearCheckoutKey();
    setNote("");
    refresh();
    onOrders();
    if (order.status === "CANCELLED")
      notify(order.reason || "库存不足，订单已取消", true);
  }
  return (
    <aside className="cart panel">
      <Header title={t("购物车")}>
        {cart.length > 0 && (
          <Action
            className="quiet"
            onClick={async () => {
              if (confirm(t("清空当前购物车？"))) {
                await api("/api/orders/cart", "DELETE");
                refresh();
              }
            }}
          >
            {t("清空")}
          </Action>
        )}
      </Header>
      {cart.length === 0 ? (
        <Empty>{t("选好菜品后，在这里结算。")}</Empty>
      ) : (
        <>
          {cart.map((l) => (
            <div className="cart-line" key={`${l.itemId}-${l.flavor}`}>
              <div>
                <b>{itemName(l.name)}</b>
                <small>
                  {flavor(l.flavor)} {money(l.priceCents)}
                </small>
              </div>
              <div className="stepper">
                <Action
                  aria-label={
                    en ? `Remove one ${itemName(l.name)}` : `减少${l.name}`
                  }
                  onClick={() => change(l, l.quantity - 1)}
                >
                  −
                </Action>
                {l.quantity}
                <Action
                  aria-label={
                    en ? `Add one ${itemName(l.name)}` : `增加${l.name}`
                  }
                  onClick={() => change(l, l.quantity + 1)}
                >
                  ＋
                </Action>
              </div>
            </div>
          ))}
          <Field label={t("配送地址")}>
            <select
              value={addressId}
              onChange={(e) => setAddress(e.target.value)}
            >
              {addresses.length === 0 && (
                <option value="">{t("请先添加地址")}</option>
              )}
              {addresses.map((a) => (
                <option value={a.id} key={a.id}>
                  {a.name} · {a.detail}
                </option>
              ))}
            </select>
          </Field>
          {!addresses.length && (
            <button className="link" onClick={onAddresses}>
              {t("添加收货地址")}
            </button>
          )}
          <Field label={t("订单备注")}>
            <input
              value={note}
              maxLength={200}
              onChange={(e) => setNote(e.target.value)}
              placeholder={t("口味或配送要求（选填）")}
            />
          </Field>
          <Field label={t("餐具数量")}>
            <select
              value={utensils}
              onChange={(e) => setUtensils(Number(e.target.value))}
            >
              {Array.from({ length: 21 }, (_, i) => (
                <option key={i} value={i}>
                  {sets(i)}
                </option>
              ))}
            </select>
          </Field>
          <Field label={t("预约送达（留空为尽快送达）")}>
            <input
              type="datetime-local"
              value={delivery}
              onChange={(e) => setDelivery(e.target.value)}
            />
          </Field>
          <p className="sub">
            {t("打包费")} {money(fees.packagingFeeCents)} {t("· 配送费")}{" "}
            {money(fees.deliveryFeeCents)}
          </p>
          <div className="total">
            <span>{t("合计")}</span>
            <strong>{money(total)}</strong>
          </div>
          <Action
            className="primary wide"
            disabled={!addressId}
            onClick={checkout}
          >
            {t("提交订单")}
          </Action>
        </>
      )}
    </aside>
  );
}
export function StudentMenu({ goto }) {
  const { t, itemName } = useLocale();
  const { revision } = useApp();
  const feeResult = useLoad("/api/orders/fees", revision);
  const shops = useLoad("/api/menu/shops", revision),
    cart = useLoad("/api/orders/cart", revision),
    addresses = useLoad("/api/user/addresses", revision);
  const [shop, setShop] = useState(""),
    [category, setCategory] = useState("");
  const selected = shop || String(shops.data?.[0]?.id || "");
  const catalog = useLoad(
    selected ? `/api/menu/shops/${selected}/catalog` : null,
    revision,
  );
  return (
    <>
      <Header title={t("校园点餐")} />
      <div className="student-grid">
        <section>
          <Load result={shops}>
            {(list) =>
              list.length ? (
                <nav className="shop-nav" aria-label={t("选择档口")}>
                  {list.map((s) => (
                    <button
                      key={s.id}
                      className={selected === String(s.id) ? "active" : ""}
                      onClick={() => {
                        setShop(String(s.id));
                        setCategory("");
                      }}
                    >
                      {itemName(s.name)}
                      <small>{s.open ? t("营业中") : t("已打烊")}</small>
                    </button>
                  ))}
                </nav>
              ) : (
                <Empty>{t("暂时没有可选档口。")}</Empty>
              )
            }
          </Load>
          {selected && (
            <Load result={catalog}>
              {(c) => (
                <>
                  <div className="catalog-head">
                    <h2>{itemName(c.shop.name)}</h2>
                    <span className={"tag " + (c.shop.open ? "green" : "")}>
                      {c.shop.open ? t("营业中") : t("已打烊")}
                    </span>
                  </div>
                  <nav className="tabs" aria-label={t("菜品分类")}>
                    {[{ id: "", name: t("全部菜品") }, ...c.categories].map(
                      (g) => (
                        <button
                          className={
                            String(g.id) === category ? "selected" : ""
                          }
                          key={g.id}
                          onClick={() => setCategory(String(g.id))}
                        >
                          {itemName(g.name)}
                        </button>
                      ),
                    )}
                  </nav>
                  <Load result={cart}>
                    {(lines) => (
                      <div className="dishes">
                        {c.items
                          .filter(
                            (i) =>
                              i.onSale &&
                              (!category || String(i.categoryId) === category),
                          )
                          .map((i) => (
                            <Dish
                              key={i.id}
                              item={i}
                              items={c.items}
                              closed={!c.shop.open}
                            />
                          ))}
                        {!c.items.some(
                          (i) =>
                            i.onSale &&
                            (!category || String(i.categoryId) === category),
                        ) && <Empty>{t("该分类暂无在售菜品。")}</Empty>}
                      </div>
                    )}
                  </Load>
                </>
              )}
            </Load>
          )}
        </section>
        <div>
          <Load result={cart}>
            {(lines) => (
              <Load result={addresses}>
                {(list) => (
                  <Load result={feeResult}>
                    {(fees) => (
                      <Cart
                        fees={fees}
                        cart={lines}
                        addresses={list}
                        onOrders={() => goto("orders")}
                        onAddresses={() => goto("addresses")}
                      />
                    )}
                  </Load>
                )}
              </Load>
            )}
          </Load>
        </div>
      </div>
    </>
  );
}
export function Addresses() {
  const { t } = useLocale();
  const { revision, refresh } = useApp();
  const result = useLoad("/api/user/addresses", revision);
  const [edit, setEdit] = useState(null);
  return (
    <>
      <Header title={t("收货地址")}>
        <button className="primary" onClick={() => setEdit({})}>
          {t("＋ 添加地址")}
        </button>
      </Header>
      <Load result={result}>
        {(list) => (
          <div className="cards">
            {list.map((a) => (
              <article className="panel" key={a.id}>
                <div className="item-top">
                  <h3>{a.name}</h3>
                  {a.isDefault && (
                    <small className="tag green">{t("默认地址")}</small>
                  )}
                </div>
                <p>{a.phone}</p>
                <p>{a.detail}</p>
                <div className="actions">
                  <button onClick={() => setEdit(a)}>{t("编辑")}</button>
                  <Action
                    className="quiet"
                    onClick={async () => {
                      if (confirm(t("删除这个地址？"))) {
                        await api(`/api/user/addresses/${a.id}`, "DELETE");
                        refresh();
                      }
                    }}
                  >
                    {t("删除")}
                  </Action>
                </div>
              </article>
            ))}
            {!list.length && <Empty>{t("还没有收货地址。")}</Empty>}
          </div>
        )}
      </Load>
      {edit && (
        <Modal
          title={edit.id ? t("编辑地址") : t("添加地址")}
          onClose={() => setEdit(null)}
        >
          <InlineForm
            onSubmit={async (d) => {
              const body = {
                ...d,
                isDefault: d.isDefault === "on",
                latitude: Number(d.latitude),
                longitude: Number(d.longitude),
              };
              await api(
                "/api/user/addresses" + (edit.id ? `/${edit.id}` : ""),
                edit.id ? "PUT" : "POST",
                body,
              );
              refresh();
              setEdit(null);
            }}
          >
            <Field label={t("收货人")}>
              <input
                name="name"
                required
                defaultValue={edit.name}
                maxLength={50}
              />
            </Field>
            <Field label={t("手机号")}>
              <input
                type="tel"
                name="phone"
                required
                defaultValue={edit.phone}
                maxLength={30}
              />
            </Field>
            <Field label={t("详细地址")}>
              <input
                name="detail"
                required
                defaultValue={edit.detail}
                maxLength={180}
                placeholder={t("校区、楼栋和房间")}
              />
            </Field>
            <div className="two">
              <Field label={t("纬度")}>
                <input
                  required
                  name="latitude"
                  type="number"
                  step="any"
                  min="-90"
                  max="90"
                  defaultValue={edit.latitude}
                  placeholder="31.2300"
                />
              </Field>
              <Field label={t("经度")}>
                <input
                  required
                  name="longitude"
                  type="number"
                  step="any"
                  min="-180"
                  max="180"
                  defaultValue={edit.longitude}
                  placeholder="121.4700"
                />
              </Field>
            </div>
            <label className="check">
              <input
                type="checkbox"
                name="isDefault"
                defaultChecked={edit.isDefault}
              />
              {t("设为默认地址")}
            </label>
            <button className="primary">{t("保存地址")}</button>
          </InlineForm>
        </Modal>
      )}
    </>
  );
}
