import { useLocale } from "./locale";
import React, { useState } from "react";
import { api, money, uploadImage } from "./api";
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
const base = "/api/menu/manage";
function CategoryForm({ group, close }) {
  const { t } = useLocale();
  const { refresh } = useApp();
  return (
    <Modal title={group.id ? t("编辑分类") : t("新增分类")} onClose={close}>
      <InlineForm
        onSubmit={async (d) => {
          await api(
            base + "/categories" + (group.id ? `/${group.id}` : ""),
            group.id ? "PUT" : "POST",
            {
              name: d.name.trim(),
              sortOrder: Number(d.sortOrder),
              enabled: d.enabled === "on",
            },
          );
          refresh();
          close();
        }}
      >
        <Field label={t("分类名称")}>
          <input required name="name" defaultValue={group.name} />
        </Field>
        <Field label={t("排列顺序")}>
          <input
            type="number"
            min="0"
            name="sortOrder"
            defaultValue={group.sortOrder || 0}
            required
          />
        </Field>
        <label className="check">
          <input
            type="checkbox"
            name="enabled"
            defaultChecked={group.enabled ?? true}
          />
          {t("启用分类")}
        </label>
        <button className="primary">{t("保存分类")}</button>
      </InlineForm>
    </Modal>
  );
}
function ItemForm({ item, catalog, close }) {
  const { t, itemName, en } = useLocale();
  const { refresh } = useApp(),
    [type, setType] = useState(item.type || "DISH"),
    [flavors, setFlavors] = useState(
      (item.flavors || []).map((g) => ({
        name: g.name,
        options: g.options.join(en ? ", " : "，"),
      })),
    ),
    [parts, setParts] = useState(item.components || []);
  const dishes = catalog.items.filter((i) => i.type === "DISH");
  const update = (list, index, changes) =>
    list.map((x, i) => (i === index ? { ...x, ...changes } : x));
  async function save(d) {
    const body = {
      name: d.name.trim(),
      type,
      categoryId: Number(d.categoryId),
      description: d.description || "",
      priceCents: Math.round(Number(d.price) * 100),
      imageUrl: d.imageFile?.size
        ? await uploadImage(d.imageFile)
        : d.imageUrl || "",
      onSale: d.onSale === "on",
      stock: Number(d.stock || 0),
      components:
        type === "COMBO"
          ? parts.map((p) => ({
              itemId: Number(p.itemId),
              quantity: Number(p.quantity),
            }))
          : [],
      flavors:
        type === "DISH"
          ? flavors.map((g) => ({
              name: g.name.trim(),
              options: g.options
                .split(/[,，]/)
                .map((s) => s.trim())
                .filter(Boolean),
            }))
          : [],
    };
    if (
      body.components.some((p) => !p.itemId || p.quantity < 1) ||
      (type === "COMBO" && !body.components.length)
    )
      throw Error("套餐至少需要一道菜品。");
    if (body.flavors.some((g) => !g.name || !g.options.length))
      throw Error("请填写口味名称和选项。");
    await api(
      base + "/items" + (item.id ? `/${item.id}` : ""),
      item.id ? "PUT" : "POST",
      body,
    );
    refresh();
    close();
  }
  return (
    <Modal title={item.id ? t("编辑商品") : t("新增商品")} onClose={close}>
      <InlineForm onSubmit={save}>
        <div className="two">
          <Field label={t("类型")}>
            <select
              value={type}
              onChange={(e) => setType(e.target.value)}
              disabled={!!item.id}
            >
              <option value="DISH">{t("菜品")}</option>
              <option value="COMBO">{t("套餐")}</option>
            </select>
          </Field>
          <Field label={t("分类")}>
            <select name="categoryId" defaultValue={item.categoryId} required>
              {catalog.categories.map((c) => (
                <option key={c.id} value={c.id}>
                  {itemName(c.name)}
                </option>
              ))}
            </select>
          </Field>
        </div>
        <Field label={t("商品名称")}>
          <input
            required
            name="name"
            defaultValue={item.name}
            maxLength={100}
          />
        </Field>
        <Field label={t("描述")}>
          <input
            name="description"
            defaultValue={item.description}
            maxLength={250}
          />
        </Field>
        <Field label={t("图片网址")}>
          <input
            name="imageUrl"
            defaultValue={item.imageUrl}
            placeholder={t("/media/… 或 https://…")}
          />
        </Field>
        <Field label={t("上传图片（可选）")}>
          <input name="imageFile" type="file" accept="image/jpeg,image/png" />
        </Field>
        <div className="two">
          <Field label={t("售价（元）")}>
            <input
              name="price"
              required
              type="number"
              step="0.01"
              min="0.01"
              defaultValue={
                item.priceCents ? (item.priceCents / 100).toFixed(2) : ""
              }
            />
          </Field>
          {!item.id && (
            <Field label={t("起始库存（份）")}>
              <input
                required
                type="number"
                min="0"
                name="stock"
                defaultValue="10"
              />
            </Field>
          )}
        </div>
        {type === "DISH" ? (
          <div className="subform">
            <div className="section-head">
              <b>{t("口味")}</b>
              <button
                type="button"
                onClick={() =>
                  setFlavors([...flavors, { name: "", options: "" }])
                }
              >
                {t("＋ 添加口味")}
              </button>
            </div>
            {flavors.map((g, i) => (
              <div className="form-row" key={i}>
                <input
                  aria-label={t("口味名称")}
                  required
                  placeholder={t("如辣度")}
                  value={g.name}
                  onChange={(e) =>
                    setFlavors(update(flavors, i, { name: e.target.value }))
                  }
                />
                <input
                  aria-label={t("口味选项")}
                  required
                  placeholder={t("微辣，中辣")}
                  value={g.options}
                  onChange={(e) =>
                    setFlavors(update(flavors, i, { options: e.target.value }))
                  }
                />
                <button
                  type="button"
                  onClick={() =>
                    setFlavors(flavors.filter((_, idx) => idx !== i))
                  }
                >
                  {t("移除")}
                </button>
              </div>
            ))}
          </div>
        ) : (
          <div className="subform">
            <div className="section-head">
              <b>{t("套餐组成")}</b>
              <button
                type="button"
                disabled={!dishes.length}
                onClick={() =>
                  setParts([...parts, { itemId: dishes[0]?.id, quantity: 1 }])
                }
              >
                {t("＋ 添加菜品")}
              </button>
            </div>
            {parts.map((p, i) => (
              <div className="form-row" key={i}>
                <select
                  aria-label={t("套餐内菜品")}
                  value={p.itemId}
                  onChange={(e) =>
                    setParts(update(parts, i, { itemId: e.target.value }))
                  }
                >
                  {dishes.map((d) => (
                    <option key={d.id} value={d.id}>
                      {itemName(d.name)}
                    </option>
                  ))}
                </select>
                <input
                  aria-label={t("份数")}
                  value={p.quantity}
                  required
                  type="number"
                  min="1"
                  onChange={(e) =>
                    setParts(update(parts, i, { quantity: e.target.value }))
                  }
                />
                <button
                  type="button"
                  onClick={() => setParts(parts.filter((_, idx) => idx !== i))}
                >
                  {t("移除")}
                </button>
              </div>
            ))}
          </div>
        )}
        <label className="check">
          <input
            name="onSale"
            type="checkbox"
            defaultChecked={item.onSale ?? true}
          />
          {t("商品起售")}
        </label>
        <button className="primary">{t("保存商品")}</button>
      </InlineForm>
    </Modal>
  );
}
function usePages(rows) {
  const { t, en } = useLocale();
  const [requested, setPage] = useState(1);
  const count = Math.max(1, Math.ceil(rows.length / 12)),
    page = Math.min(requested, count);
  const items = rows.slice((page - 1) * 12, page * 12);
  const controls =
    count > 1 ? (
      <nav className="pager" aria-label={t("分页")}>
        <button disabled={page <= 1} onClick={() => setPage(page - 1)}>
          {t("上一页")}
        </button>
        <span>
          {en ? `Page ${page} of ${count}` : `第 ${page} / ${count} 页`}
        </span>
        <button disabled={page >= count} onClick={() => setPage(page + 1)}>
          {t("下一页")}
        </button>
      </nav>
    ) : null;
  return { items, controls, reset: () => setPage(1) };
}
export function ManageMenu() {
  const { t, en, itemName } = useLocale();
  const { revision, refresh } = useApp(),
    result = useLoad(base + "/catalog", revision),
    [editing, setEditing] = useState(null),
    [group, setGroup] = useState(null),
    [filter, setFilter] = useState(""),
    [search, setSearch] = useState("");
  const page = usePages(
    (result.data?.items || []).filter(
      (i) =>
        (!filter || i.type === filter) &&
        [i.name, itemName(i.name)].some((value) =>
          value.toLowerCase().includes(search.trim().toLowerCase()),
        ),
    ),
  );
  const remove = async (path, name) => {
    if (confirm(en ? `Delete “${itemName(name)}”?` : `删除“${name}”？`)) {
      await api(base + path, "DELETE");
      refresh();
    }
  };
  return (
    <Load result={result}>
      {(c) => (
        <>
          <Header title={t("档口菜单")}>
            <span className={"tag " + (c.shop.open ? "green" : "")}>
              {itemName(c.shop.name)} ·{" "}
              {c.shop.open ? t("营业中") : t("已打烊")}
            </span>
            <Action
              onClick={async () => {
                await api(base + "/shop", "PATCH", { open: !c.shop.open });
                refresh();
              }}
            >
              {c.shop.open ? t("打烊") : t("开始营业")}
            </Action>
          </Header>
          <section className="panel">
            <Header title={en ? "Categories" : "分类"}>
              <button onClick={() => setGroup({})}>{t("＋ 新增分类")}</button>
            </Header>
            <div className="category-list">
              {c.categories.map((g) => (
                <div key={g.id}>
                  <span>
                    {itemName(g.name)}
                    {g.enabled ? "" : t("（停用）")}
                  </span>
                  <button className="quiet" onClick={() => setGroup(g)}>
                    {t("编辑")}
                  </button>
                  <Action
                    className="quiet"
                    onClick={() => remove(`/categories/${g.id}`, g.name)}
                  >
                    {t("删除")}
                  </Action>
                </div>
              ))}
            </div>
          </section>
          <section className="panel">
            <Header title={t("菜品和套餐")}>
              <input
                aria-label={t("搜索商品")}
                placeholder={t("搜索商品名称")}
                value={search}
                onChange={(e) => {
                  setSearch(e.target.value);
                  page.reset();
                }}
              />
              <select
                aria-label={t("商品类型")}
                value={filter}
                onChange={(e) => {
                  setFilter(e.target.value);
                  page.reset();
                }}
              >
                <option value="">{t("全部类型")}</option>
                <option value="DISH">{t("菜品")}</option>
                <option value="COMBO">{t("套餐")}</option>
              </select>
              <button
                className="primary"
                disabled={!c.categories.length}
                onClick={() => setEditing({})}
              >
                {t("＋ 新增商品")}
              </button>
            </Header>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>{t("商品")}</th>
                    <th>{t("售价")}</th>
                    <th>{t("可售库存")}</th>
                    <th>{t("状态")}</th>
                    <th>{t("操作")}</th>
                  </tr>
                </thead>
                <tbody>
                  {page.items.map((i) => (
                    <tr key={i.id}>
                      <td>
                        <b>{itemName(i.name)}</b>
                        <small>
                          {i.type === "COMBO" ? t("套餐") : t("菜品")}
                        </small>
                      </td>
                      <td>{money(i.priceCents)}</td>
                      <td>{i.stock}</td>
                      <td>
                        <span className="tag">
                          {i.onSale ? t("起售") : t("停售")}
                        </span>
                      </td>
                      <td>
                        <div className="actions">
                          <button onClick={() => setEditing(i)}>
                            {t("编辑")}
                          </button>
                          <Action
                            onClick={async () => {
                              const v = prompt(
                                t("库存调整量（补货为正数，扣减为负数）"),
                              );
                              if (!v) return;
                              const delta = Number(v);
                              if (!Number.isSafeInteger(delta) || !delta)
                                throw Error("请输入非零整数。");
                              await api(
                                `${base}/items/${i.id}/stock`,
                                "PATCH",
                                { delta },
                              );
                              refresh();
                            }}
                          >
                            {t("调库存")}
                          </Action>
                          <Action
                            onClick={async () => {
                              await api(
                                `${base}/items/${i.id}/availability`,
                                "PATCH",
                                { onSale: !i.onSale },
                              );
                              refresh();
                            }}
                          >
                            {en
                              ? i.onSale
                                ? "Unlist"
                                : "List"
                              : i.onSale
                                ? "停售"
                                : "起售"}
                          </Action>
                          <Action
                            className="quiet"
                            onClick={() => remove(`/items/${i.id}`, i.name)}
                          >
                            {t("删除")}
                          </Action>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {!page.items.length && <Empty>{t("没有符合条件的商品。")}</Empty>}
            {page.controls}
          </section>
          {group && <CategoryForm group={group} close={() => setGroup(null)} />}
          {editing && (
            <ItemForm
              item={editing}
              catalog={c}
              close={() => setEditing(null)}
            />
          )}
        </>
      )}
    </Load>
  );
}
export function Employees() {
  const { t } = useLocale();
  const { revision, refresh } = useApp(),
    result = useLoad("/api/user/employees", revision),
    [edit, setEdit] = useState(null),
    [search, setSearch] = useState("");
  const query = search.trim().toLowerCase();
  const page = usePages(
    (result.data || []).filter(
      (e) =>
        e.name.toLowerCase().includes(query) ||
        e.username.toLowerCase().includes(query),
    ),
  );
  return (
    <>
      <Header title={t("员工管理")}>
        <input
          aria-label={t("搜索员工")}
          placeholder={t("搜索姓名或账号")}
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            page.reset();
          }}
        />
        <button className="primary" onClick={() => setEdit({})}>
          {t("＋ 新增员工")}
        </button>
      </Header>
      <Load result={result}>
        {(rows) => (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>{t("姓名")}</th>
                  <th>{t("账号")}</th>
                  <th>{t("状态")}</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {page.items.map((e) => (
                  <tr key={e.id}>
                    <td>{e.name}</td>
                    <td>{e.username}</td>
                    <td>{e.enabled ? t("启用") : t("停用")}</td>
                    <td>
                      <button onClick={() => setEdit(e)}>{t("编辑")}</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {!page.items.length && <Empty>{t("没有符合条件的员工。")}</Empty>}
            {page.controls}
          </div>
        )}
      </Load>
      {edit && (
        <Modal
          title={edit.id ? t("编辑员工") : t("新增员工")}
          onClose={() => setEdit(null)}
        >
          <InlineForm
            onSubmit={async (d) => {
              const body = { name: d.name, enabled: d.enabled === "on" };
              if (!edit.id) body.username = d.username;
              if (d.password) body.password = d.password;
              await api(
                "/api/user/employees" + (edit.id ? `/${edit.id}` : ""),
                edit.id ? "PUT" : "POST",
                body,
              );
              refresh();
              setEdit(null);
            }}
          >
            <Field label={t("姓名")}>
              <input name="name" required defaultValue={edit.name} />
            </Field>
            {!edit.id && (
              <Field label={t("登录账号")}>
                <input required name="username" autoComplete="off" />
              </Field>
            )}
            <Field label={edit.id ? t("重设密码（选填）") : t("密码")}>
              <input
                required={!edit.id}
                minLength="8"
                type="password"
                name="password"
                autoComplete="new-password"
              />
            </Field>
            <label className="check">
              <input
                name="enabled"
                type="checkbox"
                defaultChecked={edit.enabled ?? true}
              />
              {t("启用账号")}
            </label>
            <button className="primary">{t("保存员工")}</button>
          </InlineForm>
        </Modal>
      )}
    </>
  );
}
