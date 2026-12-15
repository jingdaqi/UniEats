import { useLocale } from "./locale";
import React, { useEffect, useRef, useState } from "react";

// Draw at the physical pixel density while keeping the data table accessible below.
export function Trend({ rows, measures }) {
  const { t, en, date } = useLocale();
  const canvas = useRef(null);
  const [key, setKey] = useState(measures[0].key);
  const measure = measures.find((m) => m.key === key) || measures[0];
  useEffect(() => {
    const node = canvas.current;
    function draw() {
      const width = Math.max(220, node.clientWidth),
        height = 184;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      node.width = width * dpr;
      node.height = height * dpr;
      const ctx = node.getContext("2d");
      if (!ctx) return;
      ctx.scale(dpr, dpr);
      const values = rows.map(
        (r) => Number(r[measure.key] || 0) / (measure.factor || 1),
      );
      const max = Math.max(1, ...values),
        unit = 10 ** Math.max(0, Math.floor(Math.log10(max / 4))),
        step = Math.ceil(max / (4 * unit)) * unit,
        peak = Math.ceil(max / step) * step,
        left = 56,
        right = width - 18,
        top = 14,
        bottom = height - 31;
      const x = (i) =>
        values.length <= 1
          ? (left + right) / 2
          : left + (i * (right - left)) / (values.length - 1);
      const y = (v) => bottom - (v * (bottom - top)) / peak;
      ctx.font = "12px system-ui";
      ctx.lineWidth = 1;
      for (let value = 0; value <= peak; value += step) {
        ctx.strokeStyle = "#e2e7dd";
        ctx.beginPath();
        ctx.moveTo(left, y(value));
        ctx.lineTo(right, y(value));
        ctx.stroke();
        ctx.fillStyle = "#526659";
        ctx.textAlign = "right";
        ctx.fillText(String(Number(value.toFixed(2))), left - 6, y(value) + 4);
      }
      if (!values.length) return;
      ctx.beginPath();
      values.forEach((v, i) => {
        if (i === 0) ctx.moveTo(x(i), y(v));
        else ctx.lineTo(x(i), y(v));
      });
      ctx.strokeStyle = "#205339";
      ctx.lineWidth = 2.5;
      ctx.lineJoin = "round";
      ctx.stroke();
      const shade = ctx.createLinearGradient(0, top, 0, bottom);
      shade.addColorStop(0, "#7ca96755");
      shade.addColorStop(1, "#7ca96705");
      ctx.lineTo(right, bottom);
      ctx.lineTo(left, bottom);
      ctx.closePath();
      ctx.fillStyle = shade;
      ctx.fill();
      ctx.fillStyle = "#205339";
      for (const i of values.length < 8
        ? values.map((_, j) => j)
        : [0, values.length - 1]) {
        ctx.beginPath();
        ctx.arc(x(i), y(values[i]), 3.5, 0, Math.PI * 2);
        ctx.fill();
      }
      ctx.fillStyle = "#526659";
      ctx.textAlign = "left";
      ctx.fillText(date(rows[0].date), left, height - 6);
      if (rows.length > 1) {
        ctx.textAlign = "right";
        ctx.fillText(date(rows[rows.length - 1].date), right, height - 6);
        const intervals = Math.min(
          rows.length - 1,
          4,
          Math.floor((right - left) / 140),
        );
        ctx.textAlign = "center";
        for (let i = 1; i < intervals; i++) {
          const index = Math.round(((rows.length - 1) * i) / intervals);
          ctx.fillText(date(rows[index].date), x(index), height - 6);
        }
      }
    }
    draw();
    const resize = new ResizeObserver(draw);
    resize.observe(node);
    return () => resize.disconnect();
  }, [rows, measure.key, measure.factor, date]);
  return (
    <figure className="trend">
      <div className="tabs" aria-label={t("趋势指标")}>
        {measures.map((m) => (
          <button
            type="button"
            className={m.key === measure.key ? "selected" : ""}
            key={m.key}
            onClick={() => setKey(m.key)}
          >
            {m.label}
          </button>
        ))}
      </div>
      <canvas
        ref={canvas}
        role="img"
        aria-label={
          en
            ? `Daily trend for ${measure.label}. See the table below for values.`
            : `${measure.label}按天趋势，数据见下表。`
        }
      />
    </figure>
  );
}
