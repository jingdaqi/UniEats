import React, {
  createContext,
  useContext,
  useEffect,
  useMemo,
  useState,
} from "react";
import { english, sampleMenu } from "./english";
import { apiErrors } from "./api-errors";

const LocaleContext = createContext(null);
const preference = "unieats.locale";

function initialLanguage() {
  try {
    const saved = localStorage.getItem(preference);
    if (saved === "zh" || saved === "en") return saved;
  } catch {
    // The preference remains in memory when storage is disabled.
  }
  return /^zh\b/i.test(navigator.language) ? "zh" : "en";
}

const lookup = (dictionary, key) =>
  Object.hasOwn(dictionary, key) ? dictionary[key] : key;

function locale(language) {
  const en = language === "en";
  const tag = en ? "en-GB" : "zh-CN";
  const day = new Intl.DateTimeFormat(tag, {
    dateStyle: "medium",
    timeZone: "UTC",
  });
  const timestamp = new Intl.DateTimeFormat(tag, {
    dateStyle: "medium",
    timeStyle: "short",
  });
  const t = (text) => (en ? lookup(english, text) : text);
  const itemName = (text) => (en ? lookup(sampleMenu, text) : text);
  const message = (text) => {
    if (!en) return text;
    if (Object.hasOwn(apiErrors, text)) return apiErrors[text];
    const failed = /^请求失败（(\d+)）$/.exec(text);
    return failed ? `Request failed (${failed[1]})` : t(text);
  };
  return {
    en,
    tag,
    t,
    itemName,
    message,
    flavor: (value) => (value || "").split(" / ").map(itemName).join(" / "),
    sets: (count) =>
      count
        ? en
          ? count + (count === 1 ? " set" : " sets")
          : count + " 套"
        : t("按餐量配"),
    // Report days are calendar dates. Do not shift them to the viewer's time zone.
    date: (value) => (en ? day.format(new Date(value)) : value),
    time: (value) => (value ? timestamp.format(new Date(value)) : ""),
  };
}

export function LocaleProvider({ children }) {
  const [language, setLanguage] = useState(initialLanguage);
  const current = useMemo(() => locale(language), [language]);
  useEffect(() => {
    document.documentElement.lang = current.tag;
    document.title = "UniEats · " + current.t("校园点餐");
  }, [current]);
  function toggle() {
    const next = current.en ? "zh" : "en";
    setLanguage(next);
    try {
      localStorage.setItem(preference, next);
    } catch {
      // Storage is optional.
    }
  }
  return (
    <LocaleContext.Provider value={{ ...current, toggle }}>
      {children}
    </LocaleContext.Provider>
  );
}

export const useLocale = () => useContext(LocaleContext);

export function LanguageSwitch() {
  const { en, toggle } = useLocale();
  return (
    <button
      className="language"
      type="button"
      onClick={toggle}
      lang={en ? "zh-CN" : "en"}
      aria-label={en ? "切换到中文" : "Switch to English"}
    >
      <svg
        viewBox="0 0 24 24"
        width="17"
        height="17"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.7"
        aria-hidden="true"
      >
        <circle cx="12" cy="12" r="9.5" />
        <ellipse cx="12" cy="12" rx="4" ry="9.5" />
        <path d="M3 9h18M3 15h18" />
      </svg>
      {en ? "中文" : "English"}
    </button>
  );
}

export function ToastMessage({ message }) {
  const current = useLocale();
  return typeof message === "function"
    ? message(current)
    : current.message(message);
}
