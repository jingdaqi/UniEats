const config = require("./config");
const storageKey = "unieats.locale";

function initialLocale() {
  const saved = wx.getStorageSync(storageKey);
  if (saved === "zh" || saved === "en") return saved;
  const language = wx.getAppBaseInfo
    ? wx.getAppBaseInfo().language
    : wx.getSystemInfoSync?.().language;
  return !language || /^zh/i.test(language) ? "zh" : "en";
}

let locale = initialLocale();

const copy = {
  dateLocale: ["zh-CN", "en-GB"],
  listSeparator: ["、", ", "],
  switchLanguage: ["English", "中文"],
  tabs: [
    ["点餐", "购物车", "订单", "地址"],
    ["Menu", "Cart", "Orders", "Addresses"],
  ],
  home: ["校园点餐", "Campus dining"],
  cart: ["购物车", "Cart"],
  orders: ["我的订单", "My orders"],
  addresses: ["收货地址", "Addresses"],
  login: ["UniEats 校园点餐", "UniEats"],
  confirm: ["确认", "Confirm"],
  dismiss: ["取消", "Cancel"],
  confirmTitle: ["请确认", "Please confirm"],
  failed: ["操作失败", "Something went wrong. Please try again."],
  requestFailed: ["请求失败", "Request failed"],
  networkError: ["网络连接失败", "Unable to connect. Check your network."],

  studentLogin: ["学生登录", "Student sign-in"],
  signInHelp: [
    "已有网页账号时，使用该账号登录可同步地址和订单。",
    "Sign in with your web account to access your saved addresses and orders.",
  ],
  username: ["账号", "Username"],
  password: ["密码", "Password"],
  linkHelp: [
    "登录后会将当前微信身份绑定到此学生账号，用于微信支付。",
    "Signing in links this WeChat identity to your student account for WeChat Pay.",
  ],
  accountLogin: ["账号登录", "Sign in"],
  link: ["登录并绑定微信", "Sign in and link WeChat"],
  wechat: ["微信登录", "Sign in with WeChat"],
  useWechat: ["使用微信快捷登录", "Use WeChat sign-in"],
  useAccount: ["使用已有学生账号", "Use an existing student account"],
  demoLogin: ["本地演示账号登录", "Try the demo account"],

  chooseStall: ["选择档口", "Choose a stall"],
  open: ["营业中", "Open"],
  closed: ["已打烊", "Closed"],
  all: ["全部", "All"],
  includes: ["内含", "Includes"],
  item: ["菜品", "Dish"],
  soldOut: ["已售罄", "Sold out"],
  add: ["＋ 加入购物车", "＋ Add to cart"],
  noDishes: ["暂无在售商品。", "No dishes are available."],

  selected: ["已选菜品", "Your items"],
  clear: ["清空", "Clear cart"],
  delivery: ["配送信息", "Delivery details"],
  address: ["收货地址", "Delivery address"],
  addDeliveryAddress: ["添加收货地址", "Add delivery address"],
  utensils: ["餐具数量", "Cutlery sets"],
  automatic: ["按餐量配", "Based on meal size"],
  schedule: ["预约送达", "Schedule delivery"],
  date: ["日期", "Date"],
  time: ["时间", "Time"],
  asap: ["尽快送达", "As soon as possible"],
  orderNote: ["订单备注", "Order note"],
  optional: ["选填", "Optional"],
  packaging: ["打包费", "Packaging"],
  shipping: ["配送费", "Delivery"],
  total: ["合计", "Total"],
  checkout: ["提交订单", "Place order"],
  cartEmpty: [
    "购物车为空，去点餐页选择菜品。",
    "Your cart is empty. Add dishes from the menu.",
  ],

  editAddress: ["编辑地址", "Edit address"],
  addAddress: ["添加地址", "Add address"],
  recipient: ["收货人", "Recipient"],
  phone: ["手机号", "Phone number"],
  detail: ["详细地址", "Building and room"],
  latitude: ["纬度", "Latitude"],
  longitude: ["经度", "Longitude"],
  makeDefault: ["设为默认", "Set as default"],
  save: ["保存地址", "Save address"],
  close: ["关闭", "Close"],
  defaultAddress: ["默认地址", "Default"],
  edit: ["编辑", "Edit"],
  remove: ["删除", "Delete"],
  signOut: ["退出登录", "Sign out"],

  details: ["订单详情", "Order details"],
  back: ["返回列表", "Back to orders"],
  deliverTo: ["配送至", "Deliver to"],
  refundPending: ["退款处理中", "Refund pending"],
  refunded: ["已退款", "Refunded"],
  note: ["备注", "Note"],
  reason: ["取消原因", "Cancellation reason"],
  view: ["查看详情", "View details"],
  noOrders: ["暂无订单。", "No orders yet."],
  previous: ["上一页", "Previous"],
  next: ["下一页", "Next"],
  pagePrefix: ["第", "Page"],
  pageSuffix: ["页", ""],
  pay: config.demo
    ? ["模拟支付", "Simulate payment"]
    : ["微信支付", "WeChat Pay"],
  cancel: ["取消订单", "Cancel order"],
  reorder: ["再来一单", "Order again"],
  remind: ["催单", "Send reminder"],
  paySent: [
    config.demo ? "模拟支付已提交" : "微信支付已提交",
    "Payment submitted",
  ],
  cancelSent: ["取消订单已提交", "Cancellation submitted"],
  remindSent: ["催单已提交", "Reminder sent"],
  PROCESSING: ["处理中", "Processing"],
  PENDING_PAYMENT: ["待付款", "Awaiting payment"],
  PAID: ["待接单", "Awaiting acceptance"],
  ACCEPTED: ["待派送", "Preparing"],
  DELIVERING: ["派送中", "Out for delivery"],
  COMPLETED: ["已完成", "Completed"],
  CANCELLED: ["已取消", "Canceled"],
};

const translations = {};
for (const lang of ["zh", "en"]) {
  const labels = {};
  for (const key of Object.keys(copy))
    labels[key] = copy[key][lang === "zh" ? 0 : 1];
  translations[lang] = labels;
}
const text = () => translations[locale];

const menu = {
  "一食堂 · 风味小厨": "Canteen 1 · Campus Kitchen",
  "二食堂 · 轻食工坊": "Canteen 2 · Fresh Bites",
  招牌饭食: "Signature meals",
  饮品小食: "Snacks & drinks",
  搭配套餐: "Meal deals",
  轻食沙拉: "Salads",
  现制饮品: "Fresh drinks",
  照烧鸡腿饭: "Teriyaki chicken rice",
  照烧去骨鸡腿配时蔬米饭:
    "Boneless teriyaki chicken with rice and seasonal vegetables",
  番茄牛肉面: "Tomato beef noodles",
  慢炖番茄牛肉汤与手工面:
    "Handmade noodles in slow-cooked tomato and beef broth",
  茉莉冷泡茶: "Cold-brew jasmine tea",
  冷萃茉莉绿茶: "Cold-brewed jasmine green tea",
  鸡腿饭双享套餐: "Chicken rice meal deal",
  一份照烧鸡腿饭搭配一杯茉莉冷泡茶:
    "Teriyaki chicken rice with cold-brew jasmine tea",
  咖喱鸡排饭: "Chicken katsu curry",
  酥脆鸡排配日式咖喱和米饭: "Crispy chicken cutlet with Japanese curry and rice",
  味噌三文鱼饭: "Miso salmon bowl",
  味噌烤三文鱼配米饭和毛豆: "Miso-glazed salmon with steamed rice and edamame",
  葱油拌面: "Scallion oil noodles",
  焦香葱油和酱油拌细面: "Thin noodles tossed in toasted scallion oil and soy sauce",
  麻婆豆腐饭: "Mapo tofu rice",
  花椒豆瓣嫩豆腐配白米饭: "Silken tofu in Sichuan pepper and chilli bean sauce over rice",
  芝麻拌黄瓜: "Sesame cucumber",
  黄瓜拌烘香芝麻和米醋: "Cucumber with toasted sesame and rice vinegar",
  冰镇酸梅汤: "Iced plum tea",
  乌梅与山楂熬制的酸甜冷饮: "A tangy cooler made with smoked plums and hawthorn",
  香煎锅贴: "Pan-fried dumplings",
  六只鲜肉白菜锅贴配香醋: "Six pork and cabbage dumplings with black vinegar",
  溏心卤蛋: "Soy-marinated eggs",
  两枚酱油腌渍溏心蛋: "Two soft-boiled eggs marinated in soy sauce",
  芒果布丁: "Mango pudding",
  芒果果肉配椰奶布丁: "Coconut milk pudding topped with fresh mango",
  鸡排咖喱套餐: "Katsu curry meal deal",
  香酥鸡排咖喱饭配酸梅汤: "Chicken katsu curry with iced plum tea",
  三文鱼套餐: "Salmon meal deal",
  烤三文鱼饭配芝麻黄瓜: "Miso salmon bowl with sesame cucumber",
  麻婆豆腐套餐: "Mapo tofu meal deal",
  麻婆豆腐饭搭配香煎锅贴: "Mapo tofu rice with pan-fried dumplings",
  炙烤鸡肉沙拉: "Grilled chicken salad",
  "鸡胸肉、时令蔬菜与油醋汁":
    "Chicken breast, seasonal vegetables and vinaigrette",
  鲜榨香橙汁: "Fresh orange juice",
  现榨甜橙: "Freshly squeezed sweet oranges",
  辣度: "Spice level",
  不辣: "None",
  微辣: "Mild",
  中辣: "Medium",
};

function translate(dictionary, value) {
  return locale === "en" &&
    Object.prototype.hasOwnProperty.call(dictionary, value)
    ? dictionary[value]
    : value;
}

const menuText = (value) => translate(menu, value);
const lineLabels = (line) => ({
  ...line,
  displayName: menuText(line.name),
  displayFlavor: (line.flavor || "").split(" / ").map(menuText).join(" / "),
});

function utensils(count) {
  if (!Number(count)) return text().automatic;
  if (locale === "zh") return count + " 套";
  return Number(count) === 1 ? "1 set" : count + " sets";
}

const messages = require("./messages");
const message = (value) => translate(messages, value);
function errorText(value) {
  const label = message(value) || text().failed;
  return locale === "en" && /[\u3400-\u9fff]/.test(label)
    ? text().failed
    : label;
}

function localize(page, name) {
  const t = text();
  if (page.data.locale !== locale) {
    const data = { locale, t, ...page.localizedData?.() };
    if (page.data.error) data.error = errorText(page.lastError);
    page.setData(data);
  }
  wx.setNavigationBarTitle({ title: t[name] });
  if (name !== "login")
    t.tabs.forEach((label, index) => wx.setTabBarItem({ index, text: label }));
}

function localizedPage(name, options) {
  Page({
    ...options,
    data: { t: text(), ...options.data },
    onShow() {
      localize(this, name);
      options.onShow?.call(this);
    },
    switchLanguage() {
      locale = locale === "zh" ? "en" : "zh";
      wx.setStorageSync(storageKey, locale);
      localize(this, name);
    },
  });
}

module.exports = {
  localizedPage,
  text,
  menuText,
  lineLabels,
  utensils,
  message,
  errorText,
};
