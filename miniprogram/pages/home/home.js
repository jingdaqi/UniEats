const { localizedPage, text, menuText } = require("../../i18n");
const { req, run, money, itemPhoto, show } = require("../../helpers");
function catalogLabels({ shops, shop, groups, items }) {
  const withName = (item) => ({ ...item, displayName: menuText(item.name) });
  return {
    shops: shops.map(withName),
    shop: shop ? withName(shop) : null,
    groups: groups.map((group) =>
      group.id === "" ? { id: "", displayName: text().all } : withName(group),
    ),
    items: items.map((item) => ({
      ...withName(item),
      displayDescription: menuText(item.description) || "",
      composition: (item.parts || [])
        .map(
          (p) =>
            (menuText(p.name) || text().item + " " + p.itemId) +
            " ×" +
            p.quantity,
        )
        .join(text().listSeparator),
      flavors: item.flavors.map((g) => ({
        ...withName(g),
        displayOptions: g.options.map(menuText),
      })),
    })),
  };
}

localizedPage("home", {
  data: { shops: [], items: [], groups: [], cat: "", shopId: 0, shopIndex: 0 },
  localizedData() {
    return catalogLabels(this.data);
  },
  onShow() {
    if (getApp().authenticated())
      run(this, async () => {
        const shops = await req("/api/menu/shops");
        this.setData({
          shops: shops.map((s) => ({ ...s, displayName: menuText(s.name) })),
        });
        const i = Math.max(
          0,
          shops.findIndex((s) => s.id === this.data.shopId),
        );
        if (shops[i]) await this.catalog(i);
      });
  },
  async catalog(i) {
    const shop = this.data.shops[i];
    const c = await req(`/api/menu/shops/${shop.id}/catalog`);
    this.setData({
      shopId: shop.id,
      shopIndex: i,
      ...catalogLabels({
        shops: this.data.shops,
        shop: c.shop,
        groups: [{ id: "" }, ...c.categories],
        items: c.items
          .filter((d) => d.onSale)
          .map((d) => ({
            ...d,
            price: money(d.priceCents),
            image: itemPhoto(d.imageUrl),
            parts: (d.components || []).map((p) => ({
              ...p,
              name: c.items.find((i) => i.id === p.itemId)?.name || "",
            })),
            flavors: (d.flavors || []).map((g) => ({ ...g, selected: 0 })),
          })),
      }),
      cat: "",
    });
  },
  shop(e) {
    run(this, () => this.catalog(Number(e.detail.value)));
  },
  category(e) {
    this.setData({ cat: e.currentTarget.dataset.id });
  },
  choose(e) {
    const { index, group } = e.currentTarget.dataset;
    this.setData({
      [`items[${index}].flavors[${group}].selected`]: Number(e.detail.value),
    });
  },
  add(e) {
    run(this, async () => {
      const item = this.data.items[e.currentTarget.dataset.index],
        flavor = item.flavors.map((g) => g.options[g.selected]).join(" / ");
      const cart = await req("/api/orders/cart");
      const line = cart.find(
        (x) => x.itemId === item.id && (x.flavor || "") === flavor,
      );
      await req("/api/orders/cart", "PUT", {
        itemId: item.id,
        quantity: (line?.quantity || 0) + 1,
        flavor,
      });
      show("已加入购物车");
    });
  },
});
