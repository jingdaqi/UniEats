package io.unieats.order;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

final class ExcelReport {
    private ExcelReport() {
    }

    static byte[] render(Reports.Report report, boolean english) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            CellStyle heading = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            heading.setFont(font);
            String revenue = english ? "Revenue (CNY)" : "营业额（元）";
            String firstOrders = english ? "First-time customers" : "本店首次下单顾客";
            Sheet trends = workbook.createSheet(english ? "Daily sales" : "每日经营");
            titles(trends, heading, english ? "Date" : "日期", revenue, english ? "Orders" : "订单",
                    english ? "Completed orders" : "已完成订单", firstOrders);
            for (Reports.Daily day : report.days()) {
                Row row = trends.createRow(trends.getLastRowNum() + 1);
                row.createCell(0).setCellValue(day.date());
                row.createCell(1).setCellValue(day.revenueCents() / 100.0);
                row.createCell(2).setCellValue(day.orders());
                row.createCell(3).setCellValue(day.completed());
                row.createCell(4).setCellValue(day.newCustomers());
            }
            Sheet top = workbook.createSheet(english ? "Top 10 items" : "销量前十");
            titles(top, heading, english ? "Item" : "商品", english ? "Units sold" : "已完成订单销量");
            for (OrderQueries.Popular p : report.top()) {
                Row row = top.createRow(top.getLastRowNum() + 1);
                row.createCell(0).setCellValue(p.name());
                row.createCell(1).setCellValue(p.quantity());
            }
            Sheet summary = workbook.createSheet(english ? "Overview" : "经营概况");
            titles(summary, heading, english ? "Metric" : "指标", english ? "Value" : "值");
            summary.setColumnWidth(0, 30 * 256);
            metric(summary, revenue, report.summary().revenueCents() / 100.0);
            metric(summary, english ? "Completed orders" : "有效订单", report.summary().completed());
            metric(summary, english ? "Completion rate (%)" : "完成率（%）", 100.0 * report.summary().completionRate());
            metric(summary, english ? "Average order value (CNY)" : "客单价（元）", report.summary().averageCents() / 100.0);
            metric(summary, firstOrders, report.summary().newCustomers());
            report.statuses().forEach((key, value) -> metric(summary, key, value));
            workbook.write(result);
            return result.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("无法导出运营报表", e);
        }
    }

    private static void titles(Sheet sheet, CellStyle style, String... labels) {
        Row row = sheet.createRow(0);
        for (int i = 0; i < labels.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(labels[i]);
            cell.setCellStyle(style);
            sheet.setColumnWidth(i, 24 * 256);
        }
        sheet.createFreezePane(0, 1);
    }

    private static void metric(Sheet sheet, String name, double value) {
        Row row = sheet.createRow(sheet.getLastRowNum() + 1);
        row.createCell(0).setCellValue(name);
        row.createCell(1).setCellValue(value);
    }
}
